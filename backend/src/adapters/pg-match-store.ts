import { PreferencesDtoSchema } from "@jobflow/contract";
import type { Pool } from "pg";
import type { UserId } from "../core/identity.js";
import type { MatchPreferences } from "../core/matcher.js";
import type { MatchStore } from "../core/ports.js";
import { inTransaction } from "./pg-transaction.js";
import type { GuestMergeStep } from "./pg-user-repository.js";

const INSERT_CHUNK = 1000;

const parsePreferences = (data: unknown): MatchPreferences | undefined => {
  const parsed = PreferencesDtoSchema.safeParse(data);
  return parsed.success ? parsed.data : undefined;
};

const matchesJson = (rows: readonly { jobId: string; score: number; reasons: readonly unknown[]; userId?: string; version?: string }[]) =>
  JSON.stringify(rows.map(({ userId, version, jobId, score, reasons }) => ({ user_id: userId, version, job_id: jobId, score, reasons })));

/** `version` is text, so the microseconds that a JavaScript Date would drop survive the round trip. */
const ACTIVE_PREFERENCES = `
  SELECT p.user_id, p.updated_at::text AS version, p.data
  FROM preferences p JOIN users u ON u.id = p.user_id
  WHERE u.deleted_at IS NULL`;

export function createPgMatchStore(pool: Pick<Pool, "query" | "connect">): MatchStore {
  return {
    async pendingUsers(limit) {
      const { rows } = await pool.query<{ user_id: UserId; version: string }>(
        `SELECT p.user_id, p.updated_at::text AS version
         FROM preferences p JOIN users u ON u.id = p.user_id LEFT JOIN feed_state f ON f.user_id = p.user_id
         WHERE u.deleted_at IS NULL AND f.matched_version IS DISTINCT FROM p.updated_at
         ORDER BY p.updated_at LIMIT $1`,
        [limit]
      );
      return rows.map(({ user_id, version }) => ({ userId: user_id, version }));
    },

    async preferences(userId) {
      const { rows } = await pool.query<{ version: string; data: unknown; matched: boolean; read_at: string }>(
        `SELECT p.updated_at::text AS version, p.data, f.matched_version IS NOT DISTINCT FROM p.updated_at AS matched, now()::text AS read_at
         FROM preferences p JOIN users u ON u.id = p.user_id LEFT JOIN feed_state f ON f.user_id = p.user_id
         WHERE u.deleted_at IS NULL AND p.user_id = $1`,
        [userId]
      );
      const [row] = rows;
      return row && { preferences: parsePreferences(row.data), version: row.version, matched: row.matched, readAt: row.read_at };
    },

    async allPreferences() {
      const { rows } = await pool.query<{ user_id: UserId; version: string; data: unknown }>(ACTIVE_PREFERENCES);
      return rows.flatMap(({ user_id, version, data }) => {
        const preferences = parsePreferences(data);
        return preferences ? [{ userId: user_id, version, preferences }] : [];
      });
    },

    async replaceMatches(userId, version, since, matches) {
      await inTransaction(pool, async (client) => {
        await client.query("DELETE FROM feed_matches WHERE user_id = $1 AND matched_at < $3::timestamptz AND NOT (job_id = ANY($2::uuid[]))", [
          userId,
          matches.map(({ jobId }) => jobId),
          since
        ]);
        // A job that still matches keeps its matched_at, so it does not count as new again.
        await client.query(
          `INSERT INTO feed_matches (user_id, job_id, score, reasons)
           SELECT $1, m.job_id, m.score, m.reasons FROM jsonb_to_recordset($2) AS m(job_id uuid, score smallint, reasons jsonb)
           ON CONFLICT (user_id, job_id) DO UPDATE SET score = EXCLUDED.score, reasons = EXCLUDED.reasons`,
          [userId, matchesJson(matches)]
        );
        await client.query(
          `INSERT INTO feed_state (user_id, matched_version) VALUES ($1, $2::timestamptz)
           ON CONFLICT (user_id) DO UPDATE SET matched_version = EXCLUDED.matched_version`,
          [userId, version]
        );
      });
    },

    async addMatches(rows, cap) {
      if (rows.length === 0) return;
      for (let start = 0; start < rows.length; start += INSERT_CHUNK) {
        await pool.query(
          `INSERT INTO feed_matches (user_id, job_id, score, reasons)
           SELECT m.user_id, m.job_id, m.score, m.reasons
           FROM jsonb_to_recordset($1) AS m(user_id uuid, version text, job_id uuid, score smallint, reasons jsonb)
           JOIN users u ON u.id = m.user_id AND u.deleted_at IS NULL
           -- A user who saved new preferences since the scan read them is matched again in full instead.
           JOIN preferences p ON p.user_id = m.user_id AND p.updated_at::text = m.version
           ON CONFLICT (user_id, job_id) DO NOTHING`,
          [matchesJson(rows.slice(start, start + INSERT_CHUNK))]
        );
      }
      // Closed jobs go first, then the lowest scores.
      await pool.query(
        `DELETE FROM feed_matches m USING (
           SELECT r.user_id, r.job_id FROM (
             SELECT f.user_id, f.job_id, row_number() OVER (PARTITION BY f.user_id ORDER BY j.closed, f.score DESC, f.matched_at DESC) AS rank
             FROM feed_matches f JOIN jobs j ON j.id = f.job_id WHERE f.user_id = ANY($1::uuid[])
           ) r WHERE r.rank > $2
         ) extra
         WHERE m.user_id = extra.user_id AND m.job_id = extra.job_id`,
        [[...new Set(rows.map(({ userId }) => userId))], cap]
      );
    }
  };
}

/** A merged guest's matches are dropped: the member's preferences changed, so the member is matched again. */
export const mergeGuestFeed: GuestMergeStep = async (client, guestId) => {
  await client.query("DELETE FROM feed_matches WHERE user_id = $1", [guestId]);
  await client.query("DELETE FROM feed_state WHERE user_id = $1", [guestId]);
};
