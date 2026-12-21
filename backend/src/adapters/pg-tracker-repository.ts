import type { Pool } from "pg";
import type { TrackerRepository, TrackerStatus } from "../core/ports.js";
import type { GuestMergeStep } from "./pg-user-repository.js";
import { JOB_SUMMARY_COLUMNS, toSummary, type JobRow } from "./pg-feed-reader.js";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const FOREIGN_KEY_VIOLATION = "23503";

type EntryRow = JobRow & { status: TrackerStatus | null; updated_at: Date; updated_us: string };

export function createPgTrackerRepository(pool: Pick<Pool, "query">): TrackerRepository {
  return {
    async mark(userId, jobId, status, updatedAt) {
      if (!UUID.test(jobId)) return undefined;
      try {
        // LEAST: a clock set in the future cannot win forever. Strict <: on a tie the stored mark stays.
        await pool.query(
          `INSERT INTO tracker_entries (user_id, job_id, status, updated_at) VALUES ($1, $2, $3, LEAST($4::timestamptz, now()))
           ON CONFLICT (user_id, job_id) DO UPDATE SET status = excluded.status, updated_at = excluded.updated_at
           WHERE tracker_entries.updated_at < excluded.updated_at`,
          [userId, jobId, status, updatedAt]
        );
      } catch (error) {
        if ((error as { code?: string }).code === FOREIGN_KEY_VIOLATION) return undefined;
        throw error;
      }
      const { rows } = await pool.query<EntryRow>(
        `SELECT ${JOB_SUMMARY_COLUMNS}, t.status, t.updated_at
         FROM tracker_entries t JOIN jobs j ON j.id = t.job_id WHERE t.user_id = $1 AND t.job_id = $2`,
        [userId, jobId]
      );
      const [row] = rows;
      // A user's job was deleted between the write and the read: treat it as unknown.
      if (!row) return undefined;
      return row.status && { job: toSummary(row), status: row.status, updatedAt: row.updated_at };
    },

    async page(userId, after, limit) {
      const { rows } = await pool.query<EntryRow>(
        `SELECT ${JOB_SUMMARY_COLUMNS}, t.status, t.updated_at,
                (extract(epoch FROM t.updated_at) * 1000000)::bigint::text AS updated_us
         FROM tracker_entries t JOIN jobs j ON j.id = t.job_id
         WHERE t.user_id = $1 AND t.status IS NOT NULL
           AND ($2::bigint IS NULL
                OR (t.updated_at, t.job_id) < (timestamptz 'epoch' + $2::bigint * interval '1 microsecond', $3::uuid))
         ORDER BY t.updated_at DESC, t.job_id DESC
         LIMIT $4`,
        [userId, after?.updatedAtMicros ?? null, after?.jobId ?? null, limit]
      );
      return rows.map((row) => ({
        job: toSummary(row),
        status: row.status as TrackerStatus,
        updatedAt: row.updated_at,
        cursor: { updatedAtMicros: row.updated_us, jobId: row.id }
      }));
    }
  };
}

/** Tombstones move too, so a newer guest removal beats an older member mark. updated_at is copied as stored; strict <, so on a tie the member's row stays. */
export const mergeGuestTracker: GuestMergeStep = async (client, guestId, memberId) => {
  await client.query(
    `INSERT INTO tracker_entries (user_id, job_id, status, updated_at)
     SELECT $2, job_id, status, updated_at FROM tracker_entries WHERE user_id = $1
     ON CONFLICT (user_id, job_id) DO UPDATE SET status = excluded.status, updated_at = excluded.updated_at
     WHERE tracker_entries.updated_at < excluded.updated_at`,
    [guestId, memberId]
  );
  await client.query("DELETE FROM tracker_entries WHERE user_id = $1", [guestId]);
};
