import { createJwtAccessTokens } from "./adapters/jwt-access-tokens.js";
import { createLocalKeyManager, missingKeyManager } from "./adapters/local-key-manager.js";
import { createPgBossQueue } from "./adapters/pg-boss-queue.js";
import { createPgCvStore } from "./adapters/pg-cv-store.js";
import { createSocketCvExtractor, missingCvExtractor } from "./adapters/socket-cv-extractor.js";
import { createFirebaseIdentityVerifier } from "./adapters/oidc-auth-verifier.js";
import { createPgTrackerRepository } from "./adapters/pg-tracker-repository.js";
import { createPgDeviceRepository } from "./adapters/pg-device-repository.js";
import { createPgFeedReader } from "./adapters/pg-feed-reader.js";
import { createPgPreferencesRepository } from "./adapters/pg-preferences-repository.js";
import { createPgSessionRepository } from "./adapters/pg-session-repository.js";
import { createPgUserRepository, guestMergeSteps } from "./adapters/pg-user-repository.js";
import { loadConfig } from "./config.js";
import { createAuthService } from "./core/auth-service.js";
import { matchSoonKey, matchUserJob } from "./core/jobs.js";
import { createPool } from "./db/pool.js";
import { describeFailure } from "./logging.js";
import { createServer } from "./server.js";

async function main(): Promise<void> {
  const config = loadConfig(process.env);
  const keys = config.cvKey ? createLocalKeyManager(config.cvKey) : missingKeyManager;
  const pool = createPool(config.databaseUrl, (error) => server.log.error({ err: error }, "idle database client failed"));
  const server = await createServer({
    config,
    pool,
    auth: createAuthService({
      identities: createFirebaseIdentityVerifier(config.firebaseProjectId),
      accessTokens: createJwtAccessTokens(config.jwtSigningKeys),
      sessions: createPgSessionRepository(pool),
      users: createPgUserRepository(pool, guestMergeSteps(keys)),
      devices: createPgDeviceRepository(pool)
    }),
    preferences: createPgPreferencesRepository(pool),
    feed: createPgFeedReader(pool),
    devices: createPgDeviceRepository(pool),
    tracker: createPgTrackerRepository(pool),
    cv: { keys, store: createPgCvStore(pool), extractor: config.extractorSocket ? createSocketCvExtractor(config.extractorSocket) : missingCvExtractor },
    matchSoon: (userId, version) => queue.enqueue(matchUserJob, { userId, version }, { idempotencyKey: matchSoonKey(userId, new Date()) }),
    // Used only in development, for the test push routes. Late-bound, like matchSoon: the queue needs the server's log.
    jobs: {
      enqueue: (job, payload, options) => queue.enqueue(job, payload, options),
      status: (job, id) => queue.status(job, id)
    }
  });
  // Send-only: the API queues work and never runs it; the worker does.
  const queue = await createPgBossQueue(config.databaseUrl, { logger: server.log, role: "client" });

  for (const signal of ["SIGINT", "SIGTERM"] as const) {
    process.once(signal, () => {
      void server
        .close()
        .then(() => queue.stop())
        .then(() => pool.end())
        .finally(() => process.exit(0));
    });
  }

  await server.listen({ host: config.host, port: config.port });
  server.log.info({ port: config.port }, "listening");
}

main().catch((error: unknown) => {
  console.error(`Startup failed: ${describeFailure(error)}`);
  process.exitCode = 1;
});
