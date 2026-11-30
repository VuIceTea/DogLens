"use strict";

const { getApp, initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore } = require("firebase-admin/firestore");
const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const { createPremiumHandler } = require("./premium-handler");

initializeApp();
const terminal = defineSecret("VNPAY_TMN_CODE");
const hashSecret = defineSecret("VNPAY_HASH_SECRET");
const region = "asia-southeast1";

exports.premiumPayments = onRequest(
  { region, invoker: "public", secrets: [terminal, hashSecret] },
  createPremiumHandler({
    db: getFirestore(),
    auth: getAuth(),
    credentials: () => ({ merchant: terminal.value().trim(), secret: hashSecret.value() }),
    returnUrl: () => {
      const projectId = getApp().options.projectId || process.env.GCLOUD_PROJECT || process.env.GOOGLE_CLOUD_PROJECT;
      if (!projectId) throw new Error("Missing Firebase project ID");
      return `https://${region}-${projectId}.cloudfunctions.net/premiumPayments/return`;
    }
  })
);
