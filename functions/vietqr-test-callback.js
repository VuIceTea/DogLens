"use strict";

const { applicationDefault, initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { vietQrSandboxFromEnvironment } = require("./vietqr-sandbox");

async function main() {
  const orderId = process.argv[2];
  if (!/^[0-9a-f]{13}$/.test(orderId ?? "")) throw new Error("Supply the test order ID shown in DogLens.");
  const gateway = vietQrSandboxFromEnvironment();
  if (!gateway.configured) throw new Error("VietQR Sandbox is not configured.");
  const app = initializeApp({ projectId: process.env.FIREBASE_PROJECT_ID, credential: applicationDefault() });
  const db = getFirestore(app);
  try {
    const orderRef = db.collection("vietQrSandboxOrders").doc(orderId);
    const order = (await orderRef.get()).data();
    if (!order?.qr || order.status !== "pending" || order.expiresAt <= Date.now()) {
      throw new Error("No pending VietQR Sandbox order with that ID.");
    }
    await gateway.simulate(order.qr);
    for (let attempt = 0; attempt < 8; attempt++) {
      if ((await orderRef.get()).get("status") === "paid") {
        console.log("VietQR Sandbox callback confirmed. The order is paid.");
        return;
      }
      await new Promise((resolve) => setTimeout(resolve, 1_000));
    }
    throw new Error("VietQR accepted the test but DogLens has not recorded the callback yet.");
  } finally {
    await db.terminate();
  }
}

main().catch((error) => {
  console.error(error.message);
  process.exitCode = 1;
});
