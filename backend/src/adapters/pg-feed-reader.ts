import type { Pool } from "pg";
import type { MatchReason } from "../core/matcher.js";
import type { FeedReader, TrackerStatus } from "../core/ports.js";

export interface JobRow {
  id: string;
  title: string;
  company: string;
  location: string | null;
  remote_policy: string;
  salary: unknown;
  url: string;
  first_seen_at: Date;
  closed: boolean;
}

export const JOB_SUMMARY_COLUMNS = "j.id, j.title, j.company, j.location, j.remote_policy, j.salary, j.url, j.first_seen_at, j.closed";

export const toSummary = (row: JobRow) => ({
  jobId: row.id,
  title: row.title,
  company: row.company,
  location: row.location,
  remotePolicy: row.remote_policy,
  salary: row.salary,
  url: row.url,
  firstSeenAt: row.first_seen_at.toISOString(),
  closed: row.closed
});

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function createPgFeedReader(pool: Pick<Pool, "query">): FeedReader {
  return {
    async page(userId, after, limit) {
      // shortcut: skipped jobs still use match slots (cap 500); filter in the matcher if feeds run short
      // One direction for every key, so a row comparison is the keyset condition.
      const { rows } = await pool.query<JobRow & { score: number; reasons: MatchReason[]; matched_at: Date; first_seen_us: string; tracker_status: TrackerStatus | null }>(
        `SELECT ${JOB_SUMMARY_COLUMNS}, m.score, m.reasons, m.matched_at, t.status AS tracker_status,
                (extract(epoch FROM j.first_seen_at) * 1000000)::bigint::text AS first_seen_us
         FROM feed_matches m JOIN jobs j ON j.id = m.job_id
           LEFT JOIN tracker_entries t ON t.user_id = m.user_id AND t.job_id = m.job_id
         WHERE m.user_id = $1 AND NOT j.closed
           AND t.status IS DISTINCT FROM 'skipped'
           AND ($2::smallint IS NULL
                OR (m.score, j.first_seen_at, j.id) < ($2, timestamptz 'epoch' + $3::bigint * interval '1 microsecond', $4::uuid))
         ORDER BY m.score DESC, j.first_seen_at DESC, j.id DESC
         LIMIT $5`,
        [userId, after?.score ?? null, after?.firstSeenMicros ?? null, after?.jobId ?? null, limit]
      );
      return rows.map((row) => ({
        job: toSummary(row),
        score: row.score,
        reasons: row.reasons,
        matchedAt: row.matched_at,
        trackerStatus: row.tracker_status,
        cursor: { score: row.score, firstSeenMicros: row.first_seen_us, jobId: row.id }
      }));
    },

    async status(userId, open, markSeen) {
      const matching = pool.query<{ matching: boolean }>(
        `SELECT f.matched_version IS DISTINCT FROM p.updated_at AS matching
         FROM preferences p LEFT JOIN feed_state f ON f.user_id = p.user_id WHERE p.user_id = $1`,
        [userId]
      );
      if (!open) return { matching: (await matching).rows[0]?.matching ?? false, overview: null };
      // The CTE reads opened_at as it was before this request sets it; without markSeen nothing is set.
      const mark = markSeen
        ? `, opened AS (
                INSERT INTO feed_state (user_id, opened_at) VALUES ($1, now())
                ON CONFLICT (user_id) DO UPDATE SET opened_at = EXCLUDED.opened_at
              )`
        : "";
      const overview = pool.query<{ new_count: string; total_count: string; jobs_considered: string; last_scan_at: Date | null }>(
        `WITH previous AS (SELECT opened_at FROM feed_state WHERE user_id = $1)${mark}
         SELECT count(*) FILTER (WHERE m.matched_at > COALESCE((SELECT opened_at FROM previous), '-infinity')) AS new_count,
                count(*) AS total_count,
                (SELECT count(*) FROM jobs WHERE NOT closed) AS jobs_considered,
                (SELECT max(last_scanned_at) FROM companies) AS last_scan_at
         FROM feed_matches m JOIN jobs j ON j.id = m.job_id
           LEFT JOIN tracker_entries t ON t.user_id = m.user_id AND t.job_id = m.job_id
         WHERE m.user_id = $1 AND NOT j.closed AND t.status IS DISTINCT FROM 'skipped'`,
        [userId]
      );
      const [state, counts] = await Promise.all([matching, overview]);
      const row = counts.rows[0];
      return {
        matching: state.rows[0]?.matching ?? false,
        overview: {
          newCount: Number(row?.new_count ?? 0),
          totalCount: Number(row?.total_count ?? 0),
          jobsConsidered: Number(row?.jobs_considered ?? 0),
          lastScanAt: row?.last_scan_at ?? null
        }
      };
    },

    async job(jobId) {
      // Ids are uuids: anything else is unknown, and never reaches the query as a cast error.
      if (!UUID.test(jobId)) return undefined;
      const { rows } = await pool.query<
        JobRow & { source: string; external_id: string; accepted_countries: string[]; accepted_timezones: string[]; description_text: string; last_seen_at: Date }
      >(
        `SELECT ${JOB_SUMMARY_COLUMNS}, j.source, j.external_id, j.accepted_countries, j.accepted_timezones, j.description_text, j.last_seen_at
         FROM jobs j WHERE j.id = $1`,
        [jobId]
      );
      const [row] = rows;
      return (
        row && {
          ...toSummary(row),
          source: row.source,
          externalId: row.external_id,
          acceptedCountries: row.accepted_countries,
          acceptedTimezones: row.accepted_timezones,
          descriptionText: row.description_text,
          lastSeenAt: row.last_seen_at.toISOString()
        }
      );
    }
  };
}
