"use strict";

const { createHmac, timingSafeEqual } = require("node:crypto");

const paymentUrl = "https://pay-sandbox.sepay.vn/v1/checkout/init";

function createSePaySandbox({ merchant, secret, ipnSecret, publicBaseUrl }, fetchOrder = fetch) {
  const origin = URL.parse(publicBaseUrl ?? "");
  const publicOrigin = origin?.protocol === "https:" && !origin.username && !origin.password &&
    origin.pathname === "/" && !origin.search && !origin.hash ? origin.origin : null;
  const configured = Boolean(merchant && secret && ipnSecret && publicOrigin);
  return {
    configured,
    checkout(ref, amount) {
      const returnUrl = new URL("/sepay/return", publicOrigin).href;
      const fields = {
        order_amount: String(amount),
        merchant,
        currency: "VND",
        operation: "PURCHASE",
        order_description: "DogLens Premium",
        order_invoice_number: ref,
        success_url: returnUrl,
        error_url: returnUrl,
        cancel_url: returnUrl
      };
      const message = Object.entries(fields).map(([key, value]) => `${key}=${value}`).join(",");
      const signature = createHmac("sha256", secret).update(message).digest("base64");
      return { paymentUrl, paymentForm: new URLSearchParams({ ...fields, signature }).toString() };
    },
    acceptsIpn(key) {
      if (!configured || typeof key !== "string") return false;
      const expected = Buffer.from(ipnSecret);
      const received = Buffer.from(key);
      return received.length === expected.length && timingSafeEqual(received, expected);
    },
    async findPaidOrder(ref) {
      const url = `https://pgapi-sandbox.sepay.vn/v1/order/detail/${encodeURIComponent(ref)}`;
      const auth = Buffer.from(`${merchant}:${secret}`).toString("base64");
      const response = await fetchOrder(url, {
        headers: { Authorization: `Basic ${auth}`, Accept: "application/json" },
        redirect: "error",
        signal: AbortSignal.timeout(3500)
      });
      if (response.status === 404) return null;
      if (!response.ok) throw new Error(`SePay order lookup returned ${response.status}`);
      const { data: order } = await response.json();
      if (order?.order_invoice_number !== ref || order.order_status !== "CAPTURED" ||
          order.order_currency !== "VND" || !Array.isArray(order.transactions)) return null;
      const transaction = order.transactions.find((item) =>
        item?.transaction_status === "APPROVED" && item.transaction_type === "PAYMENT" &&
        item.transaction_currency === "VND" && typeof item.id === "string" &&
        item.id.length > 0 && item.id.length <= 128
      );
      return transaction ? { order, transaction } : null;
    }
  };
}

function sePayAmountMatches(value, amount) {
  return value === amount || value === String(amount) || value === `${amount}.00`;
}

module.exports = { createSePaySandbox, sePayAmountMatches };
