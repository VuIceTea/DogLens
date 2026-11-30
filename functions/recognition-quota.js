"use strict";

const fiveHours = 5 * 60 * 60 * 1000;
const vietnamOffset = 7 * 60 * 60 * 1000;
const recognitionLimits = Object.freeze({
  free: 50, month: 60, year: 200, windowHours: 5
});

function recognitionQuota(tier, now, usage = {}) {
  const local = new Date(now + vietnamOffset);
  const month = Date.UTC(local.getUTCFullYear(), local.getUTCMonth(), 1) - vietnamOffset;
  const free = tier === "free";
  const limit = recognitionLimits[tier];
  const start = free ? month : now >= usage.windowStart && now < usage.windowStart + fiveHours
    ? usage.windowStart : now;
  const resetAt = free
    ? Date.UTC(local.getUTCFullYear(), local.getUTCMonth() + 1, 1) - vietnamOffset
    : start + fiveHours;
  const used = free ? (usage.monthStart === month ? usage.monthCount : 0)
    : (usage.windowStart === start ? usage.windowCount : 0);
  const remaining = Math.max(0, limit - used);
  const counters = free
    ? { monthStart: month, monthCount: used + 1 }
    : { windowStart: start, windowCount: used + 1 };
  return { limit, remaining, resetAt, counters };
}

async function consumeRecognition(db, uid, membership, now = Date.now()) {
  const usageRef = db.collection("recognitionQuotas").doc(uid);
  return db.runTransaction(async (tx) => {
    const profile = await tx.get(db.collection("users").doc(uid));
    if (!profile.exists) return { error: "PROFILE_REQUIRED" };
    const current = await membership(uid, profile, now, (ref) => tx.get(ref));
    const usage = (await tx.get(usageRef)).data();
    const tier = current.active ? current.plan ?? "month" : "free";
    const { limit, remaining, resetAt, counters } = recognitionQuota(tier, now, usage);
    if (remaining === 0) return { error: "RECOGNITION_LIMIT", tier, limit, remaining, resetAt };
    tx.set(usageRef, { ...usage, ...counters });
    return { tier, limit, remaining: remaining - 1, resetAt };
  });
}

module.exports = { consumeRecognition, recognitionQuota, recognitionLimits };
