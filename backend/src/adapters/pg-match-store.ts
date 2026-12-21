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

/** The users in $1 (user_id, version) whose saved preferences are still that version. */
const CURRENT_USERS = `current_users AS (
  SELECT u.user_id FROM jsonb_to_recordset($1) AS u(user_id uuid, version text)
  JOIN users a ON a.id = u.user_id AND a.deleted_at IS NULL
  JOIN preferences p ON p.user_id = u.user_id AND p.updated_at::text = u.version)`;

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
      const { rows } = await pool.query<{ version: string; data: unknown; matched: boolean; read_at: string; snapshot: string }>(
        `SELECT p.updated_at::text AS version, p.data, f.matched_version IS NOT DISTINCT FROM p.updated_at AS matched,
                now()::text AS read_at, pg_current_snapshot()::text AS snapshot
         FROM preferences p JOIN users u ON u.id = p.user_id LEFT JOIN feed_state f ON f.user_id = p.user_id
         WHERE u.deleted_at IS NULL AND p.user_id = $1`,
        [userId]
      );
      const [row] = rows;
      return (
        row && { preferences: parsePreferences(row.data), version: row.version, matched: row.matched, readAt: row.read_at, snapshot: row.snapshot }
      );
    },

    async allPreferences() {
      const { rows } = await pool.query<{ user_id: UserId; version: string; data: unknown }>(ACTIVE_PREFERENCES);
      return rows.flatMap(({ user_id, version, data }) => {
        const preferences = parsePreferences(data);
        return preferences ? [{ userId: user_id, version, preferences }] : [];
      });
    },

    async replaceMatches(userId, version, { readAt, snapshot }, matches) {
      return inTransaction(pool, async (client) => {
        // Preferences saved since this match read them have their own match coming; the lock holds a save off until commit.
        const current = await client.query("SELECT 1 FROM preferences WHERE user_id = $1 AND updated_at::text = $2 FOR SHARE", [userId, version]);
        if (current.rowCount === 0) return false;
        // A job whose last change this match's snapshot does not see changed after this match read it: job matching
        // owns it, so it is neither deleted nor written here.
        await client.query(
          `DELETE FROM feed_matches f USING jobs j
           WHERE f.user_id = $1 AND j.id = f.job_id AND pg_visible_in_snapshot(j.changed_xid, $4::pg_snapshot)
             AND f.matched_at < $3::timestamptz AND NOT (f.job_id = ANY($2::uuid[]))`,
          [userId, matches.map(({ jobId }) => jobId), readAt, snapshot]
        );
        // A job that still matches keeps its matched_at, so it does not count as new again.
        await client.query(
          `INSERT INTO feed_matches (user_id, job_id, score, reasons)
           SELECT $1, m.job_id, m.score, m.reasons FROM jsonb_to_recordset($2) AS m(job_id uuid, score smallint, reasons jsonb)
           JOIN jobs j ON j.id = m.job_id AND pg_visible_in_snapshot(j.changed_xid, $3::pg_snapshot)
           ON CONFLICT (user_id, job_id) DO UPDATE SET score = EXCLUDED.score, reasons = EXCLUDED.reasons`,
          [userId, matchesJson(matches), snapshot]
        );
        await client.query(
          `INSERT INTO feed_state (user_id, matched_version) VALUES ($1, $2::timestamptz)
           ON CONFLICT (user_id) DO UPDATE SET matched_version = EXCLUDED.matched_version`,
          [userId, version]
        );
        return true;
      });
    },

    async newMatchAlerts() {
      const { rows } = await pool.query<{ at: string; user_id: UserId | null; count: number | null }>(
        `WITH due AS (
           SELECT m.user_id,
                  count(*) FILTER (WHERE m.matched_at > COALESCE(f.opened_at, '-infinity'))::int AS unseen,
                  bool_or(m.matched_at > GREATEST(COALESCE(f.opened_at, '-infinity'), COALESCE(f.notified_at, '-infinity'))) AS fresh
           FROM feed_matches m
           JOIN jobs j ON j.id = m.job_id AND NOT j.closed
           JOIN users u ON u.id = m.user_id AND u.deleted_at IS NULL
           LEFT JOIN feed_state f ON f.user_id = m.user_id
           LEFT JOIN tracker_entries t ON t.user_id = m.user_id AND t.job_id = m.job_id
           WHERE t.status IS DISTINCT FROM 'skipped' AND EXISTS (SELECT 1 FROM devices d WHERE d.user_id = m.user_id)
           GROUP BY m.user_id
         )
         SELECT now()::text AS at, due.user_id, due.unseen AS count
         FROM (SELECT 1) one LEFT JOIN due ON due.fresh`
      );
      const at = (rows[0] as { at: string }).at;
      return { at, alerts: rows.flatMap(({ user_id, count }) => (user_id && count ? [{ userId: user_id, count }] : [])) };
    },

    async markAlerted(userIds, at) {
      await pool.query(
        `INSERT INTO feed_state (user_id, notified_at) SELECT unnest($1::uuid[]), $2::timestamptz
         ON CONFLICT (user_id) DO UPDATE SET notified_at = GREATEST(feed_state.notified_at, EXCLUDED.notified_at)`,
        [userIds, at]
      );
    },

    async writeJobMatches(jobIds, users, rows, cap) {
      if (jobIds.length === 0) return;
      const current = JSON.stringify(users.map(({ userId, version }) => ({ user_id: userId, version })));
      await inTransaction(pool, async (client) => {
        // As replaceMatches does: a save waits for this write, so none can slip in between the version check and the write.
        await client.query(
          `SELECT p.user_id FROM jsonb_to_recordset($1) AS u(user_id uuid, version text)
           JOIN preferences p ON p.user_id = u.user_id AND p.updated_at::text = u.version
           ORDER BY p.user_id FOR SHARE OF p`,
          [current]
        );
        await client.query(
          `WITH ${CURRENT_USERS}
           DELETE FROM feed_matches f USING current_users c
           WHERE f.user_id = c.user_id AND f.job_id = ANY($2::uuid[])
             AND NOT EXISTS (SELECT 1 FROM jsonb_to_recordset($3) AS m(user_id uuid, job_id uuid) WHERE m.user_id = f.user_id AND m.job_id = f.job_id)`,
          [current, jobIds, matchesJson(rows)]
        );
        // A job that still matches keeps its matched_at, so an edit does not make it new again.
        for (let start = 0; start < rows.length; start += INSERT_CHUNK) {
          await client.query(
            `WITH ${CURRENT_USERS}
             INSERT INTO feed_matches (user_id, job_id, score, reasons)
             SELECT m.user_id, m.job_id, m.score, m.reasons
             FROM jsonb_to_recordset($2) AS m(user_id uuid, job_id uuid, score smallint, reasons jsonb)
             JOIN current_users c ON c.user_id = m.user_id
             ON CONFLICT (user_id, job_id) DO UPDATE SET score = EXCLUDED.score, reasons = EXCLUDED.reasons`,
            [current, matchesJson(rows.slice(start, start + INSERT_CHUNK))]
          );
        }
        // Closed jobs go first, then the lowest scores, then the oldest jobs: the feed's order, reversed.
        await client.query(
          `WITH ${CURRENT_USERS}
           DELETE FROM feed_matches m USING (
             SELECT r.user_id, r.job_id FROM (
               SELECT f.user_id, f.job_id,
                      row_number() OVER (PARTITION BY f.user_id ORDER BY j.closed, f.score DESC, j.first_seen_at DESC, j.id DESC) AS rank
               FROM feed_matches f JOIN jobs j ON j.id = f.job_id WHERE f.user_id IN (SELECT user_id FROM current_users)
             ) r WHERE r.rank > $2
           ) extra
           WHERE m.user_id = extra.user_id AND m.job_id = extra.job_id`,
          [current, cap]
        );
      });
    }
  };
}

/** A merged guest's matches are dropped: the member's preferences changed, so the member is matched again. */
export const mergeGuestFeed: GuestMergeStep = async (client, guestId) => {
  await client.query("DELETE FROM feed_matches WHERE user_id = $1", [guestId]);
  await client.query("DELETE FROM feed_state WHERE user_id = $1", [guestId]);
};
