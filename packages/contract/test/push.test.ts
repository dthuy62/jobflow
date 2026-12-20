import { describe, expect, it } from "vitest";
import { PUSH_MESSAGE_TYPES, PushMessageSchema } from "../src/index.js";

describe("push messages", () => {
  it("accepts feed_ready and new_matches with a count as text, as FCM data requires", () => {
    expect(PushMessageSchema.parse({ type: "feed_ready" })).toEqual({ type: "feed_ready" });
    expect(PushMessageSchema.parse({ type: "new_matches", count: "7" })).toEqual({ type: "new_matches", count: "7" });
    expect(PUSH_MESSAGE_TYPES).toEqual(["feed_ready", "new_matches"]);
  });

  it.each([
    ["an unknown type", { type: "evaluation_done" }],
    ["a zero count", { type: "new_matches", count: "0" }],
    ["a count that is not digits", { type: "new_matches", count: "7 jobs" }],
    ["a count as a number", { type: "new_matches", count: 7 }],
    ["an extra field", { type: "feed_ready", title: "Nurse in Hanoi" }]
  ])("refuses %s", (_name, message) => {
    expect(PushMessageSchema.safeParse(message).success).toBe(false);
  });
});
