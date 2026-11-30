"use strict";

const assert = require("node:assert/strict");
const test = require("node:test");
const { recognitionQuota } = require("./recognition-quota");

test("free allowance resets at the start of the Vietnam calendar month", () => {
  const before = Date.parse("2026-12-31T16:59:59Z");
  const initial = recognitionQuota("free", before);
  assert.equal(initial.limit, 50);
  const usage = { ...initial.counters, monthCount: 50 };
  assert.equal(recognitionQuota("free", before, usage).remaining, 0);
  assert.equal(recognitionQuota("free", before + 1000, usage).remaining, 50);
  assert.equal(initial.resetAt, before + 1000);
});

test("paid quotas recover after five hours and an upgrade keeps the usage in that window", () => {
  const start = Date.parse("2026-12-01T00:00:00Z");
  const initial = recognitionQuota("month", start);
  assert.equal(initial.limit, 60);
  const usage = { ...initial.counters, windowCount: 60 };
  assert.equal(recognitionQuota("month", initial.resetAt - 1, usage).remaining, 0);
  assert.equal(recognitionQuota("year", initial.resetAt - 1, usage).remaining, 140);
  assert.equal(recognitionQuota("month", initial.resetAt, usage).remaining, 60);
  assert.equal(recognitionQuota("year", initial.resetAt, usage).remaining, 200);
});
