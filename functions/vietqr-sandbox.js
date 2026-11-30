"use strict";

const { createHmac, randomBytes, timingSafeEqual } = require("node:crypto");
const QRCode = require("qrcode");

const sandboxOrigin = "https://dev.vietqr.org";
const tokenDurationSeconds = 300;

function matchesSecret(actual, expected) {
  if (typeof actual !== "string") return false;
  const left = Buffer.from(actual);
  const right = Buffer.from(expected);
  return left.length === right.length && timingSafeEqual(left, right);
}

function createVietQrSandbox({
  username, password, bankCode, bankAccount, recipient, callbackUsername, callbackPassword
}, fetchRequest = fetch) {
  const isSet = (value) => typeof value === "string" && value.trim().length > 0;
  const callbackConfigured = isSet(callbackUsername) &&
    typeof callbackPassword === "string" && callbackPassword.length >= 32 && !callbackUsername?.includes(":");
  const configured = callbackConfigured && [username, password, bankCode, bankAccount, recipient].every(isSet);

  const callbackBasic = `Basic ${Buffer.from(`${callbackUsername}:${callbackPassword}`).toString("base64")}`;
  const merchantBasic = `Basic ${Buffer.from(`${username}:${password}`).toString("base64")}`;
  const sign = (value) => createHmac("sha256", callbackPassword)
    .update(`DogLens VietQR Sandbox callback:${value}`).digest("base64url");

  async function post(path, authorization, body) {
    const response = await fetchRequest(`${sandboxOrigin}${path}`, {
      method: "POST",
      headers: { authorization, "content-type": "application/json" },
      body: body && JSON.stringify(body),
      redirect: "error",
      signal: AbortSignal.timeout(8_000)
    });
    if (!response.ok) throw new Error(`VietQR Sandbox HTTP ${response.status}`);
    return response.json();
  }

  async function merchantToken() {
    if (!configured) throw new Error("VietQR Sandbox is not configured");
    const { access_token: token } = await post("/vqr/api/token_generate", merchantBasic);
    if (typeof token !== "string" || !/^\S+$/.test(token)) throw new Error("Missing Sandbox access token");
    return `Bearer ${token}`;
  }

  return {
    configured,
    callbackConfigured,
    issueCallbackToken(authorization) {
      if (!callbackConfigured || !matchesSecret(authorization, callbackBasic)) return null;
      const expiresAt = Math.floor(Date.now() / 1000) + tokenDurationSeconds;
      const payload = `${expiresAt}.${randomBytes(16).toString("hex")}`;
      return { access_token: `${payload}.${sign(payload)}`, token_type: "Bearer", expires_in: tokenDurationSeconds };
    },
    acceptsCallback(authorization) {
      if (!callbackConfigured) return false;
      const match = /^Bearer (\d{10}\.[0-9a-f]{32})\.([\w-]{43})$/.exec(authorization ?? "");
      if (!match) return false;
      const [, payload, signature] = match;
      const now = Math.floor(Date.now() / 1000);
      const expiresAt = Number(payload.split(".")[0]);
      return expiresAt > now && expiresAt <= now + tokenDurationSeconds && matchesSecret(signature, sign(payload));
    },
    async generate(orderId, amount) {
      const result = await post("/vqr/api/qr/generate-customer", await merchantToken(), {
        bankCode, bankAccount, userBankName: recipient,
        content: `DL ${orderId}`, qrType: 0, amount, orderId, transType: "C"
      });
      if (result.orderId !== orderId || result.bankAccount !== bankAccount ||
          String(result.amount) !== String(amount) || typeof result.content !== "string" || !result.content.trim() ||
          typeof result.qrCode !== "string" || !result.qrCode.trim() || result.qrCode.length > 1024) {
        throw new Error("Sandbox response does not match the order");
      }
      const image = await QRCode.toBuffer(result.qrCode, { width: 360, margin: 3 });
      return {
        bankCode,
        bankName: result.bankName || bankCode,
        bankAccount,
        recipient: result.userBankName || recipient,
        content: result.content,
        amount,
        imageBase64: image.toString("base64")
      };
    },
    async simulate(qr) {
      const result = await post("/vqr/bank/api/test/transaction-callback", await merchantToken(), {
        bankAccount: qr.bankAccount,
        bankCode: qr.bankCode,
        amount: qr.amount,
        content: qr.content,
        transType: "C"
      });
      if (result.status !== "SUCCESS") throw new Error("VietQR Sandbox did not accept the test callback");
    }
  };
}

function vietQrSandboxFromEnvironment() {
  return createVietQrSandbox({
    username: process.env.VIETQR_SANDBOX_USERNAME,
    password: process.env.VIETQR_SANDBOX_PASSWORD,
    bankCode: process.env.VIETQR_SANDBOX_BANK_CODE,
    bankAccount: process.env.VIETQR_SANDBOX_BANK_ACCOUNT,
    recipient: process.env.VIETQR_SANDBOX_RECIPIENT,
    callbackUsername: process.env.VIETQR_CALLBACK_USERNAME,
    callbackPassword: process.env.VIETQR_CALLBACK_PASSWORD
  });
}

module.exports = { createVietQrSandbox, vietQrSandboxFromEnvironment };
