import { createFcmPushSender, readServiceAccount } from "./adapters/fcm-push-sender.js";
import { createLogPushSender } from "./adapters/log-push-sender.js";
import { createPgBossQueue } from "./adapters/pg-boss-queue.js";
import { createPgDeviceRepository } from "./adapters/pg-device-repository.js";
import { createPgJobIndex } from "./adapters/pg-job-index.js";
import { createPgMatchStore } from "./adapters/pg-match-store.js";
import { createPgUserRepository } from "./adapters/pg-user-repository.js";
import { createJobSources } from "./adapters/sources/index.js";
import { DEV_ONLY_COMPANIES, SEED_COMPANIES } from "./adapters/sources/seed-companies.js";
import { loadWorkerConfig } from "./config.js";
import { matchDueJobs, scanCompany } from "./core/feed.js";
import type { UserId } from "./core/identity.js";
import { GUEST_IDLE_DAYS, matchDueJobsJob, matchPending, matchUserJob, matchUserKey, notifyNewMatches as notifyNewMatchesJob, pushSend, removeIdleGuestsJob, scanAll, scanCompanyJob, systemHeartbeat } from "./core/jobs.js";
import { matchUserAndTell, notifyNewMatches, sendPush } from "./core/push.js";
import { createPool } from "./db/pool.js";
import { createWorkerLogger, describeFailure, describeJobFailure } from "./logging.js";

const HEARTBEAT_CRON = "* * * * *";
/**
 * 06:00 and 14:00 in Vietnam (UTC+7, no daylight saving): a posting stays open for days or weeks, so twice a day is
 * fresh enough, and it means at most two alerts a day. The morning scan is ready when people wake up.
 */
const SCAN_CRON = "0 23,7 * * *";
/** 45 minutes after each scan: time for every company's scan and the minute-by-minute job matching to finish. */
const NOTIFY_CRON = "45 23,7 * * *";
const MATCH_PENDING_CRON = "* * * * *";
const MATCH_DUE_JOBS_CRON = "* * * * *";
const MATCH_PENDING_BATCH = 1000;
/** 03:00 in Vietnam, when the fewest people are using the app. */
const REMOVE_IDLE_GUESTS_CRON = "0 20 * * *";
/** Small, because each guest can take hundreds of matches along within the statement timeout. */
const REMOVE_IDLE_GUESTS_BATCH = 100;

async function main(): Promise<void> {
  const config = loadWorkerConfig(process.env);
  const logger = createWorkerLogger();
  const pool = createPool(config.databaseUrl, (error) => logger.error({ err: error }, "idle database client failed"));
  const queue = await createPgBossQueue(config.databaseUrl, { logger, role: "worker" });
  const index = createPgJobIndex(pool);
  const store = createPgMatchStore(pool);
  const devOnly = config.env !== "production";
  const sources = createJobSources({ devOnly });
  const devices = createPgDeviceRepository(pool);
  const users = createPgUserRepository(pool);
  const sender = config.fcmServiceAccountFile ? createFcmPushSender({ serviceAccount: readServiceAccount(config.fcmServiceAccountFile) }) : createLogPushSender(logger);

  for (const signal of ["SIGINT", "SIGTERM"] as const) {
    process.once(signal, () => {
      void queue
        .stop()
        .then(() => pool.end())
        .finally(() => process.exit(0));
    });
  }

  try {
    await index.addCompanies(devOnly ? [...SEED_COMPANIES, ...DEV_ONLY_COMPANIES] : SEED_COMPANIES);
    // Before any matching: change markers a restore from a dump carried over would otherwise hide jobs from full matches.
    await index.forgetRestoredChanges();
    await queue.register(systemHeartbeat, async () => {
      logger.info({ job: systemHeartbeat.name }, "heartbeat");
    });
    await queue.register(scanAll, async () => {
      // One scan per company and hour, so a slow hour cannot pile scans up.
      const hour = new Date().toISOString().slice(0, 13);
      for (const companyId of await index.companyIds()) {
        await queue.enqueue(scanCompanyJob, { companyId }, { idempotencyKey: `${companyId}:${hour}` });
      }
    });
    await queue.register(scanCompanyJob, async ({ companyId }, signal) => {
      try {
        const result = await scanCompany({ index, store, sources }, companyId, signal);
        logger.info({ job: scanCompanyJob.name, companyId, ...result }, "company scanned");
      } catch (error) {
        // The queue logs the failure without its message; this says which board and why (a source error's code, such
        // as HTTP_404 or UNREADABLE, never holds posting content), so a dead board can be told from a changed one.
        const { type, code } = describeJobFailure(error);
        logger.warn({ job: scanCompanyJob.name, companyId, type, code }, "company scan failed");
        throw error;
      }
    });
    await queue.register(matchDueJobsJob, async () => {
      const matched = await matchDueJobs({ index, store });
      if (matched > 0) logger.info({ job: matchDueJobsJob.name, matched }, "jobs matched");
    });
    await queue.register(matchPending, async () => {
      for (const { userId, version } of await store.pendingUsers(MATCH_PENDING_BATCH)) {
        await queue.enqueue(matchUserJob, { userId, version }, { idempotencyKey: matchUserKey(userId, version, new Date()) });
      }
    });
    await queue.register(matchUserJob, async ({ userId }) => {
      await matchUserAndTell({ index, store }, userId as UserId, (version) =>
        queue.enqueue(pushSend, { userId, message: { type: "feed_ready" } }, { idempotencyKey: `feed_ready:${userId}:${version}` })
      );
    });
    await queue.register(notifyNewMatchesJob, async () => {
      // Keyed by user and hour: a retried run queues no second alert for those the failed run reached.
      const run = new Date().toISOString().slice(0, 13);
      const alerts = await notifyNewMatches(store, (userId, count) =>
        queue.enqueue(pushSend, { userId, message: { type: "new_matches", count } }, { idempotencyKey: `new_matches:${userId}:${run}` })
      );
      logger.info({ job: notifyNewMatchesJob.name, alerts }, "new-match alerts queued");
    });
    await queue.register(pushSend, ({ userId, message }) => sendPush({ devices, sender }, userId as UserId, message));
    await queue.register(removeIdleGuestsJob, async (_payload, signal) => {
      let removed = 0;
      let batch: number;
      do {
        batch = await users.removeIdleGuests(GUEST_IDLE_DAYS, REMOVE_IDLE_GUESTS_BATCH);
        removed += batch;
      } while (batch === REMOVE_IDLE_GUESTS_BATCH && !signal.aborted);
      logger.info({ job: removeIdleGuestsJob.name, removed }, "idle guests removed");
    });
    await queue.schedule(systemHeartbeat, HEARTBEAT_CRON, {});
    await queue.schedule(scanAll, SCAN_CRON, {});
    await queue.schedule(notifyNewMatchesJob, NOTIFY_CRON, {});
    await queue.schedule(matchPending, MATCH_PENDING_CRON, {});
    await queue.schedule(matchDueJobsJob, MATCH_DUE_JOBS_CRON, {});
    await queue.schedule(removeIdleGuestsJob, REMOVE_IDLE_GUESTS_CRON, {});
  } catch (error) {
    await queue.stop();
    await pool.end();
    throw error;
  }
  logger.info({}, "worker started");
}

main().catch((error: unknown) => {
  console.error(`Worker failed: ${describeFailure(error)}`);
  // A process that stays up would look healthy to whatever should restart it.
  process.exit(1);
});
