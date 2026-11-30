"use strict";

const express = require("express");
const { applicationDefault, initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore } = require("firebase-admin/firestore");
const { createPremiumHandler } = require("./premium-handler");
const { createSePaySandbox } = require("./sepay-sandbox");
const { vietQrSandboxFromEnvironment } = require("./vietqr-sandbox");

function requireEnvironment(name) {
  const value = process.env[name]?.trim();
  if (!value) throw new Error(`Set ${name} before starting the Sandbox server.`);
  return value;
}

const projectId = requireEnvironment("FIREBASE_PROJECT_ID");
const firebase = initializeApp({ projectId, credential: applicationDefault() });
const db = getFirestore(firebase);
const auth = getAuth(firebase);
const vietQr = vietQrSandboxFromEnvironment();
const sePay = createSePaySandbox({
  merchant: process.env.SEPAY_SANDBOX_MERCHANT_ID?.trim(),
  secret: process.env.SEPAY_SANDBOX_SECRET_KEY?.trim(),
  ipnSecret: process.env.SEPAY_SANDBOX_IPN_SECRET?.trim(),
  publicBaseUrl: process.env.SEPAY_SANDBOX_PUBLIC_BASE_URL?.trim()
});
const server = express();
server.disable("x-powered-by");
server.set("trust proxy", "loopback");
server.get("/health", (_req, res) => res.json({ status: "ok", gateway: "sandbox" }));
server.use(express.json({ limit: "8kb" }));
server.get("/sepay/health", (_req, res) => res.json({
  status: "ok", gateway: "sepay-sandbox", configured: sePay.configured
}));
server.use("/sepay", createPremiumHandler({ db, auth, sePay }));
server.get("/vietqr/health", (_req, res) => res.json({
  status: "ok", gateway: "vietqr-sandbox", configured: vietQr.configured, callbackConfigured: vietQr.callbackConfigured
}));
server.use("/vietqr", createPremiumHandler({ db, auth, vietQr }));
const merchant = process.env.VNPAY_TMN_CODE?.trim();
const secret = process.env.VNPAY_HASH_SECRET?.trim();
if (merchant && secret) {
  const publicUrl = new URL(requireEnvironment("VNPAY_PUBLIC_BASE_URL"));
  if (publicUrl.protocol !== "https:" || publicUrl.username || publicUrl.password ||
      publicUrl.pathname !== "/" || publicUrl.search || publicUrl.hash) {
    throw new Error("VNPAY_PUBLIC_BASE_URL must be a public HTTPS origin, without a path or query.");
  }
  server.use(createPremiumHandler({
    db,
    auth,
    credentials: () => ({ merchant, secret }),
    returnUrl: () => new URL("/return", publicUrl).href
  }));
}

const host = process.env.HOST || "127.0.0.1";
const port = Number(process.env.PORT || "9080");
server.listen(port, host, () => {
  console.log(`DogLens payment Sandbox listening on http://${host}:${port}`);
  console.log(`SePay Sandbox route /sepay is ${sePay.configured ? "configured" : "waiting for credentials or public URL"}`);
  console.log(`VietQR Sandbox route /vietqr is ${vietQr.configured ? "configured" : "waiting for credentials"}`);
});
