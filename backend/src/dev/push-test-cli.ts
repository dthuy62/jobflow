import { createPgBossQueue } from "../adapters/pg-boss-queue.js";
import { createPool } from "../db/pool.js";
import { describeFailure } from "../logging.js";
import { parsePushTestArgs, runPushTest } from "./push-test.js";

// Run by `npm run push:test` inside the worker container. Its own file with no "am I the entry point" check, like
// migrate-cli. Development only: a production database never gets a push it did not earn.
const quiet = { info: () => undefined, warn: () => undefined, error: () => undefined };

if (process.env.JOBFLOW_ENV !== "development") {
  console.error("push:test runs only with JOBFLOW_ENV=development.");
  process.exitCode = 1;
} else {
  const url = process.env.DATABASE_URL;
  if (!url) throw new Error("DATABASE_URL is not set.");
  const pool = createPool(url, () => undefined);
  let queue: Awaited<ReturnType<typeof createPgBossQueue>> | undefined;
  try {
    const args = parsePushTestArgs(process.argv.slice(2));
    queue = await createPgBossQueue(url, { logger: quiet, role: "client" });
    const { ok, line } = await runPushTest({ pool, queue }, args);
    console.log(line);
    if (!ok) process.exitCode = 1;
  } catch (error) {
    console.error(error instanceof Error && error.message.startsWith("Usage:") ? error.message : `push:test failed: ${describeFailure(error)}`);
    process.exitCode = 1;
  } finally {
    await queue?.stop();
    await pool.end();
  }
}
