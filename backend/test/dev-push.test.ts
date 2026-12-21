import { DevPushDtoSchema } from "@jobflow/contract";
import { describe, expect, it } from "vitest";
import type { JobDefinition, JobQueue, JobStatus } from "../src/core/jobs.js";
import { asUser, createTestServer, testConfig } from "./support/server.js";

const ID = "6e1e2f49-87d0-4a8e-9fb5-d88589fc83bf";
/** The stub auth gives the first token a server sees this id. */
const FIRST_USER = "user-1";

/** Records what is queued; `status` answers from `jobs`, keyed by id. */
function fakeQueue(jobs: Record<string, JobStatus<unknown> & { readonly name: string }> = {}) {
  const queued: { name: string; payload: unknown }[] = [];
  const queue: Pick<JobQueue, "enqueue" | "status"> = {
    async enqueue(job, payload) {
      queued.push({ name: job.name, payload });
      return ID;
    },
    async status<T>(job: JobDefinition<T>, id: string) {
      const found = jobs[id];
      return found && found.name === job.name ? (found as unknown as JobStatus<T>) : undefined;
    }
  };
  return { queue, queued };
}

const dev = { ...testConfig, env: "development" as const };

describe("/api/v1/dev/push", () => {
  it("queues the real push for the caller only, and answers 202 with its id", async () => {
    const { queue, queued } = fakeQueue();
    const { server } = await createTestServer({ config: dev, jobs: queue });
    const userId = FIRST_USER;
    const response = await server.inject({ method: "POST", url: "/api/v1/dev/push", headers: asUser("a"), payload: { type: "new_matches", count: 3 } });
    expect(response.statusCode).toBe(202);
    expect(DevPushDtoSchema.parse(response.json())).toEqual({ id: ID, state: "queued", sent: 0, removedTokens: 0, error: null });
    expect(queued).toEqual([{ name: "push.send", payload: { userId, message: { type: "new_matches", count: 3 } } }]);

    await server.inject({ method: "POST", url: "/api/v1/dev/push", headers: asUser("a"), payload: { type: "feed_ready" } });
    expect(queued[1]).toEqual({ name: "push.send", payload: { userId, message: { type: "feed_ready" } } });
    await server.close();
  });

  it("refuses a body that names a user, and a count below 1", async () => {
    const { queue, queued } = fakeQueue();
    const { server } = await createTestServer({ config: dev, jobs: queue });
    for (const payload of [{ type: "feed_ready", userId: ID }, { type: "new_matches", count: 0 }, { type: "unknown" }]) {
      const response = await server.inject({ method: "POST", url: "/api/v1/dev/push", headers: asUser("a"), payload });
      expect(response.statusCode, JSON.stringify(payload)).toBe(400);
    }
    expect(queued).toEqual([]);
    await server.close();
  });

  it("shows the caller's push as sent, sending or failed with its code", async () => {
    const payload = { userId: FIRST_USER, message: { type: "feed_ready" } };
    const jobs = {
      [ID]: { name: "push.send", state: "done" as const, payload, output: { sent: 2, removedTokens: 1 }, error: null },
      "11111111-1111-4111-8111-111111111111": { name: "push.send", state: "running" as const, payload, output: null, error: null },
      "22222222-2222-4222-8222-222222222222": { name: "push.send", state: "failed" as const, payload, output: null, error: "403 SENDER_ID_MISMATCH" }
    };
    const { server: withJobs } = await createTestServer({ config: dev, jobs: fakeQueue(jobs).queue });
    const get = async (id: string) => (await withJobs.inject({ url: `/api/v1/dev/push/${id}`, headers: asUser("a") })).json();
    expect(await get(ID)).toEqual({ id: ID, state: "sent", sent: 2, removedTokens: 1, error: null });
    expect(await get("11111111-1111-4111-8111-111111111111")).toMatchObject({ state: "sending", sent: 0 });
    expect(await get("22222222-2222-4222-8222-222222222222")).toMatchObject({ state: "failed", error: "403 SENDER_ID_MISMATCH" });
    await withJobs.close();
  });

  it("answers 404 for another user's push, an unknown id or another job's id, and 400 for a malformed id", async () => {
    const jobs = {
      [ID]: { name: "push.send", state: "done" as const, payload: { userId: "someone-else", message: { type: "feed_ready" } }, output: { sent: 1, removedTokens: 0 }, error: null },
      "33333333-3333-4333-8333-333333333333": { name: "feed.match-user", state: "done" as const, payload: {}, output: null, error: null }
    };
    const { server } = await createTestServer({ config: dev, jobs: fakeQueue(jobs).queue });
    for (const id of [ID, "44444444-4444-4444-8444-444444444444", "33333333-3333-4333-8333-333333333333"]) {
      expect((await server.inject({ url: `/api/v1/dev/push/${id}`, headers: asUser("a") })).statusCode, id).toBe(404);
    }
    expect((await server.inject({ url: "/api/v1/dev/push/not-a-uuid", headers: asUser("a") })).statusCode).toBe(400);
    await server.close();
  });

  it("answers 401 without a token", async () => {
    const { server } = await createTestServer({ config: dev, jobs: fakeQueue().queue });
    expect((await server.inject({ method: "POST", url: "/api/v1/dev/push", payload: { type: "feed_ready" } })).statusCode).toBe(401);
    expect((await server.inject({ url: `/api/v1/dev/push/${ID}` })).statusCode).toBe(401);
    await server.close();
  });

  it.each(["test", "production"] as const)("does not exist in %s, even with a queue", async (env) => {
    const { queue, queued } = fakeQueue();
    const { server } = await createTestServer({ config: { ...testConfig, env }, jobs: queue });
    const post = await server.inject({ method: "POST", url: "/api/v1/dev/push", headers: asUser("a"), payload: { type: "feed_ready" } });
    expect(post.statusCode).toBe(404);
    expect((await server.inject({ url: `/api/v1/dev/push/${ID}`, headers: asUser("a") })).statusCode).toBe(404);
    expect(queued).toEqual([]);
    await server.close();
  });
});
