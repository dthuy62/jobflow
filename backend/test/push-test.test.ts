import { describe, expect, it } from "vitest";
import type { JobDefinition, JobStatus } from "../src/core/jobs.js";
import { parsePushTestArgs, runPushTest } from "../src/dev/push-test.js";

const USER = "75985a92-0000-4000-8000-000000000001";
const ID = "6e1e2f49-87d0-4a8e-9fb5-d88589fc83bf";

/** A database whose latest device belongs to `latest`; `--user` users have devices only if listed in `withDevices`. */
function fakePool(latest: string | undefined, withDevices: readonly string[] = latest ? [latest] : []) {
  return {
    async query(sql: string, params: unknown[] = []) {
      if (sql.includes("ORDER BY")) return { rows: latest ? [{ user_id: latest }] : [] };
      return { rows: [{ devices: withDevices.includes(params[0] as string) ? 1 : 0 }] };
    }
  };
}

/** A queue whose job walks through `states`, one per status call. */
function fakeQueue(states: readonly (Omit<JobStatus<unknown>, "payload"> | undefined)[]) {
  const queued: unknown[] = [];
  let call = 0;
  return {
    queued,
    queue: {
      async enqueue<T>(_job: JobDefinition<T>, payload: T) {
        queued.push(payload);
        return ID;
      },
      async status<T>() {
        const state = states[Math.min(call++, states.length - 1)];
        return state ? ({ ...state, payload: {} } as JobStatus<T>) : undefined;
      }
    }
  };
}

const noWait = { pollMs: 0, timeoutMs: 50 };

describe("parsePushTestArgs", () => {
  it("defaults to a new-jobs alert of 3", () => {
    expect(parsePushTestArgs([])).toEqual({ message: { type: "new_matches", count: 3 } });
  });

  it("takes a silent refresh, a count and a user", () => {
    expect(parsePushTestArgs(["--type", "feed_ready"])).toEqual({ message: { type: "feed_ready" } });
    expect(parsePushTestArgs(["--count", "5", "--user", USER])).toEqual({ message: { type: "new_matches", count: 5 }, userId: USER });
  });

  it.each([[["--type", "spam"]], [["--count", "0"]], [["--count", "x"]], [["--user", "not-a-uuid"]], [["--to", "someone"]]])("refuses %j with the usage", (argv) => {
    expect(() => parsePushTestArgs(argv)).toThrow(/Usage: npm run push:test/);
  });
});

describe("runPushTest", () => {
  it("sends to the user whose device registered last and reports the devices reached", async () => {
    const { queue, queued } = fakeQueue([{ state: "queued", output: null, error: null }, { state: "done", output: { sent: 1, removedTokens: 0 }, error: null }]);
    const result = await runPushTest({ pool: fakePool(USER), queue }, parsePushTestArgs([]), noWait);
    expect(queued).toEqual([{ userId: USER, message: { type: "new_matches", count: 3 } }]);
    expect(result).toEqual({ ok: true, line: "Sent new_matches (3) to 1 device of user 75985a92…" });
  });

  it("says how many dead tokens it dropped", async () => {
    const { queue } = fakeQueue([{ state: "done", output: { sent: 0, removedTokens: 2 }, error: null }]);
    const result = await runPushTest({ pool: fakePool(USER), queue }, parsePushTestArgs(["--type", "feed_ready"]), noWait);
    expect(result).toEqual({ ok: false, line: "Sent feed_ready to 0 devices of user 75985a92…, and dropped 2 tokens FCM no longer accepts. Open the app to register again." });
  });

  it("reports FCM's code when the push failed", async () => {
    const { queue } = fakeQueue([{ state: "failed", output: null, error: "403 PERMISSION_DENIED SENDER_ID_MISMATCH" }]);
    const result = await runPushTest({ pool: fakePool(USER), queue }, parsePushTestArgs([]), noWait);
    expect(result).toEqual({ ok: false, line: "Failed: 403 PERMISSION_DENIED SENDER_ID_MISMATCH. See docker compose logs worker." });
  });

  it("names FCM's answer, not the worker, when the worker keeps retrying a failure", async () => {
    const { queue } = fakeQueue([{ state: "queued", output: null, error: "403 PERMISSION_DENIED SENDER_ID_MISMATCH" }]);
    const result = await runPushTest({ pool: fakePool(USER), queue }, parsePushTestArgs([]), noWait);
    expect(result).toEqual({ ok: false, line: `FCM keeps answering 403 PERMISSION_DENIED SENDER_ID_MISMATCH; the worker is retrying. Job ${ID}.` });
  });

  it("asks whether the worker runs when nothing has happened yet", async () => {
    const { queue } = fakeQueue([{ state: "queued", output: null, error: null }]);
    const result = await runPushTest({ pool: fakePool(USER), queue }, parsePushTestArgs([]), noWait);
    expect(result).toEqual({ ok: false, line: `Still queued after 0 s. Is the worker running? Job ${ID}.` });
  });

  it("queues nothing when no device is registered, or the named user has none", async () => {
    const { queue, queued } = fakeQueue([]);
    await expect(runPushTest({ pool: fakePool(undefined), queue }, parsePushTestArgs([]), noWait)).resolves.toEqual({
      ok: false,
      line: "No device is registered. Open the dev app and sign in first."
    });
    await expect(runPushTest({ pool: fakePool(USER, []), queue }, parsePushTestArgs(["--user", USER]), noWait)).resolves.toEqual({
      ok: false,
      line: "User 75985a92… has no registered device. Open the dev app and sign in first."
    });
    expect(queued).toEqual([]);
  });
});
