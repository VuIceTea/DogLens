"use strict";

const { createHash } = require("node:crypto");
const { isIP } = require("node:net");
const { plans, readCallback, paymentUrl, paymentOutcome } = require("./vnpay");
const { sePayAmountMatches } = require("./sepay-sandbox");
const { consumeRecognition, recognitionLimits } = require("./recognition-quota");

const orderLifetimeMs = 15 * 60 * 1000;
const requestIdPattern = /^[0-9a-f-]{36}$/i;
const upgradeOptions = { month: ["year"], year: [] };

function createPremiumHandler({ db, auth, credentials, returnUrl, vietQr, sePay }) {
  const refPattern = vietQr ? /^[a-f0-9]{13}$/ : /^[a-f0-9]{40}$/;
  const orders = db.collection(sePay ? "sePaySandboxOrders" : vietQr ? "vietQrSandboxOrders" : "premiumOrders");
  const profiles = db.collection("users");
  const entitlements = db.collection("premiumEntitlements");
  const sessions = db.collection(sePay ? "sePaySandboxSessions" : vietQr ? "vietQrSandboxSessions" : "premiumCheckoutSessions");
  const gatewayAvailable = sePay?.configured ?? vietQr?.configured ?? true;

  async function readMembership(uid, profile, now, get) {
    const expires = profile.get("premiumUntil");
    const premiumUntil = Number(expires) || 0;
    const active = expires == null ? profile.get("membership") === "PREMIUM" : premiumUntil > now;
    if (!active) return { active, premiumUntil, plan: null, availablePlans: Object.keys(plans) };
    const stored = (await get(entitlements.doc(uid))).data();
    let plan = stored?.premiumUntil === premiumUntil && Object.hasOwn(plans, stored.plan) ? stored.plan : null;
    if (!plan && premiumUntil) {
      const history = await Promise.all(["premiumOrders", "vietQrSandboxOrders", "sePaySandboxOrders"].map((name) =>
        get(db.collection(name).where("uid", "==", uid).where("status", "==", "paid"))
      ));
      const latest = history.flatMap((snapshot) => snapshot.docs.map((doc) => doc.data()))
        .filter((order) => Object.hasOwn(plans, order.plan))
        .sort((a, b) => (b.resolvedAt ?? b.createdAt) - (a.resolvedAt ?? a.createdAt))[0];
      plan = latest?.plan ?? null;
    }
    return { active, premiumUntil, plan, availablePlans: upgradeOptions[plan] ?? [] };
  }

  async function grantPremium(tx, order, now) {
    const profileRef = profiles.doc(order.uid);
    const profile = await tx.get(profileRef);
    if (!profile.exists) return false;
    const current = await readMembership(order.uid, profile, now, (ref) => tx.get(ref));
    const premiumUntil = Math.max(now, current.premiumUntil) + order.days * 24 * 60 * 60 * 1000;
    const plan = current.plan === "year" ? current.plan : order.plan;
    tx.update(profileRef, { premiumUntil });
    tx.set(entitlements.doc(order.uid), { plan, premiumUntil });
    return true;
  }

  function checkoutLink(req, order, ref, merchant, secret) {
    if (sePay) return sePay.checkout(ref, order.amount);
    const ip = order.ip ?? (isIP(req.ip ?? "") ? req.ip : "127.0.0.1");
    return { paymentUrl: paymentUrl({ merchant, secret, ref, order, ip, returnUrl: returnUrl() }) };
  }

  async function handleSePayIpn(req, res) {
    if (req.method !== "POST") return res.sendStatus(405);
    if (!gatewayAvailable) return res.sendStatus(503);
    if (!sePay.acceptsIpn(req.get("X-Secret-Key"))) return res.sendStatus(401);
    const { notification_type: type, order: reported, transaction } = req.body ?? {};
    if (type === "TRANSACTION_VOID") return res.json({ success: true });
    const ref = reported?.order_invoice_number;
    const transactionId = transaction?.transaction_id;
    if (type !== "ORDER_PAID" || typeof ref !== "string" || !refPattern.test(ref) ||
        typeof transactionId !== "string" || !transactionId.trim() || transactionId.length > 128 ||
        reported.order_status !== "CAPTURED" || reported.order_currency !== "VND" ||
        transaction.transaction_status !== "APPROVED" || transaction.transaction_type !== "PAYMENT" ||
        transaction.transaction_currency !== "VND") {
      return res.status(400).json({ error: "INVALID_TRANSACTION" });
    }
    const error = await settleSePayOrder(ref, reported, transaction, transactionId);
    if (error) return res.status(error === "PROFILE_REQUIRED" ? 503 : 400).json({ error });
    return res.json({ success: true });
  }

  async function settleSePayOrder(ref, reported, transaction, transactionId) {
    const orderRef = orders.doc(ref);
    const eventRef = db.collection("sePaySandboxTransactions")
      .doc(createHash("sha256").update(transactionId).digest("hex"));
    return db.runTransaction(async (tx) => {
      const order = (await tx.get(orderRef)).data();
      if (!order || !sePayAmountMatches(reported.order_amount, order.amount) ||
          !sePayAmountMatches(transaction.transaction_amount, order.amount)) return "TRANSACTION_MISMATCH";
      const previous = (await tx.get(eventRef)).data();
      if (previous) return previous.orderId === ref ? null : "TRANSACTION_ALREADY_USED";
      if (order.status === "paid") return null;
      if (order.status !== "pending") return "ORDER_CLOSED";
      const now = Date.now();
      if (!(await grantPremium(tx, order, now))) return "PROFILE_REQUIRED";
      tx.create(eventRef, { orderId: ref });
      tx.update(orderRef, { status: "paid", resolvedAt: now, transactionNo: transactionId });
      return null;
    });
  }

  function ipnReply(res, code, message) {
    return res.json({ RspCode: code, Message: message });
  }

  async function handleIpn(req, res, merchant, secret) {
    if (req.method !== "GET") return res.sendStatus(405);
    const params = readCallback(req.originalUrl, merchant, secret);
    if (!params) return ipnReply(res, "97", "Invalid signature");
    const ref = params.vnp_TxnRef;
    if (!refPattern.test(ref ?? "")) return ipnReply(res, "01", "Order not found");

    const orderRef = orders.doc(ref);
    const [code, message] = await db.runTransaction(async (tx) => {
      const snapshot = await tx.get(orderRef);
      const order = snapshot.data();
      const outcome = paymentOutcome(order, params);
      if (outcome.code) return [outcome.code, outcome.message];
      const now = Date.now();
      if (outcome.status === "paid" && !(await grantPremium(tx, order, now))) {
        return ["99", "Profile unavailable"];
      }
      tx.update(orderRef, {
        status: outcome.status,
        responseCode: params.vnp_ResponseCode,
        transactionStatus: params.vnp_TransactionStatus,
        resolvedAt: now,
        transactionNo: params.vnp_TransactionNo ?? null
      });
      return ["00", "Confirm success"];
    });
    return ipnReply(res, code, message);
  }

  function vietQrError(res, status, reason) {
    return res.status(status).json({ error: true, errorReason: reason, toastMessage: reason, object: null });
  }

  async function handleVietQrCallback(req, res) {
    const authorization = req.get("Authorization");
    if (!vietQr.callbackConfigured) return vietQrError(res, 503, "GATEWAY_NOT_CONFIGURED");
    if (req.path === "/api/token_generate") {
      const grant = vietQr.issueCallbackToken(authorization);
      return grant ? res.json(grant) : vietQrError(res, 401, "INVALID_CREDENTIALS");
    }
    if (!vietQr.acceptsCallback(authorization)) return vietQrError(res, 401, "INVALID_TOKEN");
    const event = req.body;
    if (!event || typeof event.orderId !== "string" || !refPattern.test(event.orderId) ||
        typeof event.transactionid !== "string" || !event.transactionid.trim() || event.transactionid.length > 128 ||
        !["string", "number"].includes(typeof event.amount) || event.transType !== "C" ||
        !Number.isSafeInteger(event.transactiontime)) {
      return vietQrError(res, 400, "INVALID_TRANSACTION");
    }
    const orderRef = orders.doc(event.orderId);
    const eventId = createHash("sha256").update(event.transactionid).digest("hex");
    const eventRef = db.collection("vietQrSandboxTransactions").doc(eventId);
    const error = await db.runTransaction(async (tx) => {
      const order = (await tx.get(orderRef)).data();
      if (!order?.qr) return "ORDER_NOT_FOUND";
      if (event.bankaccount !== order.qr.bankAccount || event.content !== order.qr.content ||
          String(event.amount) !== String(order.amount) ||
          event.transactiontime < order.createdAt || event.transactiontime > order.expiresAt) {
        return "TRANSACTION_MISMATCH";
      }
      const previous = (await tx.get(eventRef)).data();
      if (previous) return previous.orderId === event.orderId ? null : "TRANSACTION_ALREADY_USED";
      if (order.status !== "pending") return "ORDER_CLOSED";
      const now = Date.now();
      if (!(await grantPremium(tx, order, now))) return "PROFILE_REQUIRED";
      tx.create(eventRef, { orderId: event.orderId });
      tx.update(orderRef, { status: "paid", resolvedAt: now, transactionNo: event.transactionid });
      return null;
    });
    if (error) return vietQrError(res, 400, error);
    return res.json({ error: false, errorReason: null, toastMessage: null, object: { reftransactionid: eventId } });
  }

  async function authenticatedUid(req) {
    const match = /^Bearer (\S+)$/.exec(req.get("Authorization") ?? "");
    if (!match) return null;
    try {
      const token = await auth.verifyIdToken(match[1], true);
      return token.uid;
    } catch {
      return null;
    }
  }

  async function createCheckout(req, res, uid, merchant, secret) {
    if (!gatewayAvailable) return res.status(503).json({ error: "GATEWAY_NOT_CONFIGURED" });
    const { plan, requestId, expectedAmount, expectedDays } = req.body ?? {};
    if (typeof plan !== "string" || !Object.hasOwn(plans, plan) || !requestIdPattern.test(requestId ?? "")) {
      return res.status(400).json({ error: "INVALID_REQUEST" });
    }
    const { amount, days } = plans[plan];
    if (expectedAmount !== amount || (expectedDays !== undefined && expectedDays !== days)) {
      return res.status(409).json({ error: "PRICE_CHANGED" });
    }
    const ref = createHash("sha256").update(`${uid}:${requestId}`).digest("hex").slice(0, vietQr ? 13 : 40);
    const orderRef = orders.doc(ref);
    const sessionRef = sessions.doc(uid);
    const now = Date.now();
    const result = await db.runTransaction(async (tx) => {
      const profile = await tx.get(profiles.doc(uid));
      if (!profile.exists) return { error: "PROFILE_REQUIRED" };
      const membership = await readMembership(uid, profile, now, (ref) => tx.get(ref));
      if (!membership.availablePlans.includes(plan)) return { error: "PLAN_NOT_AVAILABLE" };
      const existing = await tx.get(orderRef);
      if (existing.exists) return { order: existing.data() };
      const session = await tx.get(sessionRef);
      const lastRef = session.get("orderId");
      if (lastRef && lastRef !== ref) {
        const lastOrder = (await tx.get(orders.doc(lastRef))).data();
        if (lastOrder?.status === "pending" && lastOrder.expiresAt > now) {
          return { error: "ORDER_PENDING" };
        }
      }
      const ip = isIP(req.ip ?? "") ? req.ip : "127.0.0.1";
      const order = { uid, plan, amount, days, ip, requestId, status: "pending", createdAt: now, expiresAt: now + orderLifetimeMs };
      tx.create(orderRef, order);
      tx.set(sessionRef, { orderId: ref });
      return { order };
    });
    if (result.error) return res.status(409).json({ error: result.error });
    const order = result.order;
    if (order.uid !== uid || order.plan !== plan || (order.requestId && order.requestId !== requestId) ||
        order.status !== "pending" || order.expiresAt <= now) {
      return res.status(409).json({ error: "ORDER_CLOSED" });
    }
    if (order.amount !== amount || order.days !== days) {
      return res.status(409).json({ error: "PRICE_CHANGED" });
    }
    if (!vietQr) return res.json({ orderId: ref, ...checkoutLink(req, order, ref, merchant, secret) });
    const generated = order.qr ?? await vietQr.generate(ref, amount);
    const qr = await db.runTransaction(async (tx) => {
      const saved = (await tx.get(orderRef)).data();
      if (saved?.status !== "pending" || saved.expiresAt <= Date.now()) return null;
      if (saved.qr) return saved.qr;
      tx.update(orderRef, { qr: generated });
      return generated;
    });
    if (!qr) return res.status(409).json({ error: "ORDER_CLOSED" });
    return res.json({ orderId: ref, qr });
  }

  async function readStatus(req, res, uid, merchant, secret) {
    const requested = req.query.orderId;
    if (requested !== undefined && (typeof requested !== "string" || !refPattern.test(requested))) {
      return res.status(400).json({ error: "INVALID_REQUEST" });
    }
    const ref = requested ?? (await sessions.doc(uid).get()).get("orderId");
    let order = ref ? (await orders.doc(ref).get()).data() : null;
    if (requested && (!order || order.uid !== uid)) return res.sendStatus(404);
    if (sePay?.configured && order?.uid === uid && order.status === "pending") {
      try {
        const paid = await sePay.findPaidOrder(ref);
        if (paid && !(await settleSePayOrder(ref, paid.order, paid.transaction, `detail:${paid.transaction.id}`))) {
          order = (await orders.doc(ref).get()).data();
        }
      } catch (error) {
        console.warn("SePay order lookup unavailable", error.code ?? error.name);
      }
    }
    const profile = await profiles.doc(uid).get();
    const ownOrder = order?.uid === uid ? order : null;
    const now = Date.now();
    const membership = await readMembership(uid, profile, now, (ref) => ref.get());
    const status = ownOrder?.status === "pending" && ownOrder.expiresAt <= now
      ? "expired" : ownOrder?.status ?? "none";
    const resumable = status === "pending" && membership.availablePlans.includes(ownOrder.plan);
    const preparing = resumable && vietQr && !ownOrder.qr;
    return res.json({
      plans,
      recognitionLimits,
      status: preparing ? "preparing" : status,
      gatewayAvailable,
      orderId: ownOrder ? ref : null,
      plan: ownOrder?.plan ?? null,
      pendingPrice: resumable ? { amount: ownOrder.amount, days: ownOrder.days } : null,
      premiumUntil: membership.premiumUntil,
      premiumActive: membership.active,
      currentPlan: membership.plan,
      availablePlans: membership.availablePlans,
      requestId: preparing ? ownOrder.requestId : null,
      qr: resumable && vietQr ? ownOrder.qr ?? null : null,
      ...(resumable && !vietQr && gatewayAvailable
        ? checkoutLink(req, ownOrder, ref, merchant, secret) : { paymentUrl: null })
    });
  }

  return async (req, res) => {
      res.set("Cache-Control", "no-store");
      try {
        if (vietQr && req.method === "POST" &&
            (req.path === "/api/token_generate" || req.path === "/bank/api/transaction-sync")) {
          return await handleVietQrCallback(req, res);
        }
        const { merchant, secret } = credentials?.() ?? {};
        if (sePay && req.path === "/ipn") return await handleSePayIpn(req, res);
        if (!sePay && !vietQr && req.path === "/ipn") return await handleIpn(req, res, merchant, secret);
        if (!vietQr && req.path === "/return" && req.method === "GET") {
          return res.type("html").send(
            '<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>DogLens Premium</title>' +
            "<main><h1>DogLens Premium</h1><p>Hãy quay lại ứng dụng để xem trạng thái gói của bạn.</p></main></html>"
          );
        }
        if ((req.path !== "/recognition-quota" || req.method !== "POST") &&
            (req.path !== "/checkout" || req.method !== "POST") &&
            (req.path !== "/status" || req.method !== "GET")) return res.sendStatus(404);
        const uid = await authenticatedUid(req);
        if (!uid) return res.sendStatus(401);
        if (req.path === "/recognition-quota") {
          const result = await consumeRecognition(db, uid, readMembership);
          return res.status(result.error === "RECOGNITION_LIMIT" ? 429 : result.error ? 409 : 200).json(result);
        }
        if (req.path === "/checkout") return await createCheckout(req, res, uid, merchant, secret);
        return await readStatus(req, res, uid, merchant, secret);
      } catch (error) {
        console.error("Premium payment operation failed", error.code ?? error.name);
        if (!sePay && !vietQr && req.path === "/ipn") return ipnReply(res, "99", "Internal error");
        if (vietQr && req.path === "/bank/api/transaction-sync") return vietQrError(res, 500, "CALLBACK_FAILED");
        return res.status(500).json({ error: "SERVER_ERROR" });
      }
  };
}

module.exports = { createPremiumHandler };
