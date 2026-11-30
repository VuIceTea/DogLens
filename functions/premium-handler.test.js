"use strict";

const assert = require("node:assert/strict");
const { createHmac } = require("node:crypto");
const { once } = require("node:events");
const test = require("node:test");
const express = require("express");
const { createPremiumHandler } = require("./premium-handler");
const { createSePaySandbox } = require("./sepay-sandbox");
const { canonicalQuery, sign } = require("./vnpay");
const { createVietQrSandbox } = require("./vietqr-sandbox");

function testFirestore(documents = new Map([["users/test-user", { premiumUntil: 0 }]])) {
  const query = (name, filters = []) => ({
    where: (key, operator, value) => {
      assert.equal(operator, "==");
      return query(name, [...filters, [key, value]]);
    },
    get: async () => ({
      docs: Array.from(documents.entries())
        .filter(([path, doc]) => path.startsWith(name + "/") && filters.every(([key, value]) => doc[key] === value))
        .map(([, doc]) => ({ data: () => doc }))
    })
  });
  const tx = {
    get: (ref) => ref.get(),
    set: (ref, value) => documents.set(ref.path, value),
    create: (ref, value) => {
      assert.equal(documents.has(ref.path), false);
      tx.set(ref, value);
    },
    update: (ref, value) => {
      assert.equal(documents.has(ref.path), true);
      tx.set(ref, { ...documents.get(ref.path), ...value });
    }
  };
  return {
    collection: (name) => ({
      ...query(name),
      doc: (id) => {
        const path = `${name}/${id}`;
        return {
          path,
          get: async () => {
            const value = documents.get(path);
            return { exists: value !== undefined, data: () => value, get: (key) => value?.[key] };
          }
        };
      }
    }),
    runTransaction: (callback) => callback(tx)
  };
}

test("standalone HTTP checkout grants Premium once, after a valid IPN", async (t) => {
  const app = express();
  const merchant = "TEST1234";
  const secret = "fixture-secret";
  const returnUrl = "https://doglens.example.test/return";
  app.use(express.json(), createPremiumHandler({
    db: testFirestore(),
    auth: {
      verifyIdToken: async (token, checkRevoked) => {
        assert.equal(checkRevoked, true);
        assert.equal(token, "test-token");
        return { uid: "test-user" };
      }
    },
    credentials: () => ({ merchant, secret }),
    returnUrl: () => returnUrl
  }));
  const server = app.listen(0, "127.0.0.1");
  t.after(() => server.close());
  await once(server, "listening");
  const base = `http://127.0.0.1:${server.address().port}`;
  const authorization = { Authorization: "Bearer test-token" };
  const status = () => fetch(`${base}/status`, { headers: authorization }).then((response) => response.json());

  const unauthenticated = await fetch(`${base}/status`);
  assert.equal(unauthenticated.status, 401);
  await unauthenticated.text();

  const available = await status();
  assert.deepEqual(available.plans.month, { amount: 49000, days: 30 });
  assert.deepEqual(available.plans.year, { amount: 399000, days: 365 });
  assert.equal(available.premiumActive, false);

  const createCheckout = (amount, days) => fetch(`${base}/checkout`, {
    method: "POST",
    headers: { ...authorization, "Content-Type": "application/json" },
    body: JSON.stringify({
      plan: "month",
      expectedAmount: amount,
      expectedDays: days,
      requestId: "8e8a5399-f808-45a1-aeaf-9ade74d94e21"
    })
  });
  const outdatedQuote = await createCheckout(49000, 1);
  assert.equal(outdatedQuote.status, 409);
  assert.deepEqual(await outdatedQuote.json(), { error: "PRICE_CHANGED" });
  assert.equal((await status()).status, "none");

  const checkout = await createCheckout(available.plans.month.amount, available.plans.month.days);
  assert.equal(checkout.status, 200);
  const { orderId, paymentUrl } = await checkout.json();
  assert.equal(new URL(paymentUrl).hostname, "sandbox.vnpayment.vn");
  assert.equal(new URL(paymentUrl).searchParams.get("vnp_ReturnUrl"), returnUrl);
  const pending = await status();
  assert.equal(pending.status, "pending");
  assert.deepEqual(pending.pendingPrice, available.plans.month);
  assert.equal(pending.premiumUntil, 0);

  const query = canonicalQuery({
    vnp_TmnCode: merchant,
    vnp_TxnRef: orderId,
    vnp_Amount: "4900000",
    vnp_ResponseCode: "00",
    vnp_TransactionStatus: "00",
    vnp_TransactionNo: "12345"
  });
  const ipn = (signature) => fetch(`${base}/ipn?${query}&vnp_SecureHash=${signature}`).then((response) => response.json());
  assert.equal((await ipn("f".repeat(128))).RspCode, "97");
  assert.equal((await status()).status, "pending");
  const signature = sign(query, secret);
  assert.equal((await ipn(signature)).RspCode, "00");
  const paid = await status();
  assert.equal(paid.status, "paid");
  assert.equal(paid.premiumActive, true);
  assert.ok(paid.premiumUntil > Date.now());
  assert.equal((await ipn(signature)).RspCode, "02");
  assert.equal((await status()).premiumUntil, paid.premiumUntil);
});

test("VietQR can verify the callback before it issues Sandbox API credentials", () => {
  const callbackUsername = "doglens-test";
  const callbackPassword = "test-password-used-only-by-this-fixture";
  const provider = createVietQrSandbox({ callbackUsername, callbackPassword });
  const basic = Buffer.from(`${callbackUsername}:${callbackPassword}`).toString("base64");
  assert.equal(provider.configured, false);
  assert.equal(provider.callbackConfigured, true);
  assert.equal(provider.issueCallbackToken("Basic wrong"), null);
  const grant = provider.issueCallbackToken(`Basic ${basic}`);
  assert.ok(provider.acceptsCallback(`Bearer ${grant.access_token}`));
});

test("SePay activates Premium once and allows a monthly member to buy only the annual upgrade", async (t) => {
  const merchant = "MERCHANT_FIXTURE";
  const secret = "checkout-fixture-key";
  const ipnSecret = "ipn-fixture-key";
  const publicBaseUrl = "https://doglens.example.test";
  let providerOrder;
  const sePay = createSePaySandbox({ merchant, secret, ipnSecret, publicBaseUrl }, async (url, options) => {
    assert.equal(options.headers.Authorization, "Basic " + Buffer.from(merchant + ":" + secret).toString("base64"));
    if (!providerOrder) return new Response(null, { status: 404 });
    assert.equal(url, "https://pgapi-sandbox.sepay.vn/v1/order/detail/" + providerOrder.order_invoice_number);
    return Response.json({ data: providerOrder });
  });
  assert.equal(createSePaySandbox({ merchant, secret, ipnSecret }).configured, false);
  const app = express();
  app.use(express.json());
  const documents = new Map([["users/test-user", { premiumUntil: 0 }]]);
  app.use("/sepay", createPremiumHandler({
    db: testFirestore(documents),
    auth: { verifyIdToken: async () => ({ uid: "test-user" }) },
    sePay
  }));
  const server = app.listen(0, "127.0.0.1");
  t.after(() => server.close());
  await once(server, "listening");
  const base = `http://127.0.0.1:${server.address().port}/sepay`;
  const authorization = { Authorization: "Bearer test-token" };
  const status = () => fetch(`${base}/status`, { headers: authorization }).then((r) => r.json());
  const createCheckout = (requestId, plan = "month") => fetch(`${base}/checkout`, {
    method: "POST",
    headers: { ...authorization, "Content-Type": "application/json" },
    body: JSON.stringify({
      plan, expectedAmount: plan === "month" ? 49000 : 399000,
      expectedDays: plan === "month" ? 30 : 365, requestId
    })
  });
  const checkout = await createCheckout("8e8a5399-f808-45a1-aeaf-9ade74d94e21");
  assert.equal(checkout.status, 200);
  const { orderId, paymentUrl, paymentForm } = await checkout.json();
  assert.equal(paymentUrl, "https://pay-sandbox.sepay.vn/v1/checkout/init");
  const form = new URLSearchParams(paymentForm);
  const returnUrl = publicBaseUrl + "/sepay/return";
  const signatureInput = "order_amount=49000,merchant=MERCHANT_FIXTURE,currency=VND,operation=PURCHASE," +
    `order_description=DogLens Premium,order_invoice_number=${orderId},success_url=${returnUrl},` +
    `error_url=${returnUrl},cancel_url=${returnUrl}`;
  assert.equal(form.get("signature"), createHmac("sha256", secret).update(signatureInput).digest("base64"));
  assert.equal(form.get("order_invoice_number"), orderId);
  assert.equal(form.get("success_url"), returnUrl);
  assert.equal((await status()).paymentForm, paymentForm);
  const returned = await fetch(`${base}/return?status=success`);
  assert.equal(returned.status, 200);
  await returned.text();
  assert.equal((await status()).premiumActive, false);

  const event = {
    notification_type: "ORDER_PAID",
    order: { order_invoice_number: orderId, order_status: "CAPTURED", order_currency: "VND", order_amount: "49000.00" },
    transaction: {
      transaction_id: "sandbox-transaction", transaction_status: "APPROVED",
      transaction_type: "PAYMENT", transaction_currency: "VND", transaction_amount: "49000"
    }
  };
  const callback = (key, payload) => fetch(`${base}/ipn`, {
    method: "POST",
    headers: { "X-Secret-Key": key, "Content-Type": "application/json" },
    body: JSON.stringify(payload)
  });
  assert.equal((await callback(secret, event)).status, 401);
  assert.equal((await callback(ipnSecret, {
    ...event, transaction: { ...event.transaction, transaction_amount: "49000.01" }
  })).status, 400);
  assert.equal((await callback(ipnSecret, {
    ...event, transaction: { ...event.transaction, transaction_status: "DECLINED" }
  })).status, 400);
  assert.equal((await status()).premiumActive, false);
  assert.deepEqual(await (await callback(ipnSecret, event)).json(), { success: true });
  const paid = await status();
  assert.equal(paid.status, "paid");
  assert.equal(paid.premiumActive, true);
  assert.equal(paid.currentPlan, "month");
  assert.deepEqual(paid.availablePlans, ["year"]);
  assert.deepEqual(await (await callback(ipnSecret, event)).json(), { success: true });
  assert.equal((await status()).premiumUntil, paid.premiumUntil);

  // Simulate the account of a member who paid before plan tracking was added.
  documents.delete("premiumEntitlements/test-user");
  assert.equal((await status()).currentPlan, "month");
  const chargeQuota = (headers) => fetch(`${base}/recognition-quota`, { method: "POST", headers });
  const unauthorizedQuota = await chargeQuota({});
  assert.equal(unauthorizedQuota.status, 401);
  await unauthorizedQuota.text();
  const monthlyQuota = await chargeQuota(authorization);
  assert.equal(monthlyQuota.status, 200);
  const monthUsage = await monthlyQuota.json();
  assert.equal(monthUsage.limit, 60);
  assert.equal(monthUsage.remaining, 59);
  documents.set("recognitionQuotas/test-user", {
    ...documents.get("recognitionQuotas/test-user"), windowCount: 60
  });
  const blocked = await chargeQuota(authorization);
  assert.equal(blocked.status, 429);
  assert.equal((await blocked.json()).resetAt, monthUsage.resetAt);
  const repeatedMonth = await createCheckout("3f9dd229-10fe-454e-bc01-677cd03859a0");
  assert.equal(repeatedMonth.status, 409);
  assert.deepEqual(await repeatedMonth.json(), { error: "PLAN_NOT_AVAILABLE" });

  const next = await createCheckout("cd76fc6d-f3e5-4505-8fc3-57aeae2f77ec", "year");
  assert.equal(next.status, 200);
  const { orderId: nextRef } = await next.json();
  providerOrder = {
    ...event.order, order_invoice_number: nextRef, order_amount: "398000.00",
    transactions: [{ ...event.transaction, id: "sepay-rest-transaction", transaction_amount: "399000" }]
  };
  assert.equal((await status()).status, "pending");
  providerOrder.order_amount = "399000.00";
  const reconciled = await status();
  assert.equal(reconciled.status, "paid");
  assert.equal(reconciled.premiumUntil, paid.premiumUntil + 365 * 24 * 60 * 60 * 1000);
  assert.equal(reconciled.currentPlan, "year");
  assert.deepEqual(reconciled.availablePlans, []);
  assert.equal((await (await chargeQuota(authorization)).json()).remaining, 139);
  assert.deepEqual(await (await callback(ipnSecret, {
    ...event, order: providerOrder, transaction: { ...providerOrder.transactions[0], transaction_id: "sepay-next-ipn" }
  })).json(), { success: true });
  assert.equal((await status()).premiumUntil, reconciled.premiumUntil);
  const repeatedYear = await createCheckout("fac7baa4-71c9-44e2-9472-e87a502382aa", "year");
  assert.deepEqual(await repeatedYear.json(), { error: "PLAN_NOT_AVAILABLE" });
  documents.set("users/test-user", { premiumUntil: Date.now() - 1000 });
  assert.deepEqual((await status()).availablePlans, ["month", "year"]);
});

test("VietQR Sandbox verifies a test callback before granting Premium exactly once", async (t) => {
  const callbackUsername = "doglens-test";
  const callbackPassword = "test-password-used-only-by-this-fixture";
  let simulatedTransfer;
  const vietQr = createVietQrSandbox({
    username: "merchant-fixture",
    password: "merchant-test-password",
    bankCode: "MB",
    bankAccount: "sandbox-test-account",
    recipient: "TEST RECIPIENT",
    callbackUsername,
    callbackPassword
  }, async (url, options) => {
    assert.equal(new URL(url).origin, "https://dev.vietqr.org");
    if (url.endsWith("/api/token_generate")) {
      assert.ok(options.headers.authorization.startsWith("Basic "));
      return Response.json({ access_token: "merchant-fixture-token" });
    }
    assert.equal(options.headers.authorization, "Bearer merchant-fixture-token");
    const body = JSON.parse(options.body);
    if (url.endsWith("/api/qr/generate-customer")) {
      assert.equal(body.orderId.length, 13);
      assert.equal(body.qrType, 0);
      return Response.json({ ...body, content: `TEST ${body.content}`, qrCode: "DOG LENS TEST FIXTURE" });
    }
    assert.ok(url.endsWith("/bank/api/test/transaction-callback"));
    simulatedTransfer = body;
    return Response.json({ status: "SUCCESS" });
  });
  const app = express();
  app.use(express.json());
  app.use("/vietqr", createPremiumHandler({
    db: testFirestore(),
    auth: { verifyIdToken: async (token) => {
      assert.equal(token, "test-token");
      return { uid: "test-user" };
    } },
    vietQr
  }));
  const server = app.listen(0, "127.0.0.1");
  t.after(() => server.close());
  await once(server, "listening");
  const base = `http://127.0.0.1:${server.address().port}/vietqr`;
  const post = (path, authorization, data) => fetch(base + path, {
    method: "POST",
    headers: { Authorization: authorization, "Content-Type": "application/json" },
    body: data && JSON.stringify(data)
  });
  const status = () => fetch(`${base}/status`, { headers: { Authorization: "Bearer test-token" } }).then((r) => r.json());
  const checkout = await post("/checkout", "Bearer test-token", {
    plan: "month", expectedAmount: 49000, expectedDays: 30, requestId: "8e8a5399-f808-45a1-aeaf-9ade74d94e21"
  });
  assert.equal(checkout.status, 200);
  const { orderId, qr } = await checkout.json();
  assert.ok(qr.imageBase64.startsWith("iVBORw0KGgo"));
  assert.equal((await status()).premiumUntil, 0);
  await vietQr.simulate(qr);
  assert.equal(simulatedTransfer.content, qr.content);

  const credentials = Buffer.from(`${callbackUsername}:${callbackPassword}`).toString("base64");
  const grant = await post("/api/token_generate", `Basic ${credentials}`);
  assert.equal(grant.status, 200);
  const authorization = `Bearer ${(await grant.json()).access_token}`;
  const event = {
    orderId, transactionid: "fixture-transaction", transactiontime: Date.now(), transType: "C",
    bankaccount: simulatedTransfer.bankAccount, amount: simulatedTransfer.amount, content: simulatedTransfer.content
  };
  const callback = (auth, body) => post("/bank/api/transaction-sync", auth, body);
  assert.equal((await callback("Bearer invalid", event)).status, 401);
  assert.equal((await callback(authorization, { ...event, amount: 1 })).status, 400);
  assert.equal((await callback(authorization, { ...event, transType: "D" })).status, 400);
  assert.equal((await status()).premiumActive, false);
  assert.equal((await callback(authorization, event)).status, 200);
  const paid = await status();
  assert.equal(paid.premiumActive, true);
  assert.equal(paid.status, "paid");
  assert.equal((await callback(authorization, event)).status, 200);
  assert.equal((await status()).premiumUntil, paid.premiumUntil);
});
