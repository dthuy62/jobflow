import { JobDtoSchema } from "@jobflow/contract";
import type { Pool } from "pg";
import type { IndexedJob, JobIndex, SourcedJob } from "../core/ports.js";
import { inTransaction } from "./pg-transaction.js";

/** What a source supplies: the contract's job without the fields the index sets. */
const SourcedJobSchema = JobDtoSchema.omit({ jobId: true, firstSeenAt: true, lastSeenAt: true, closed: true });
const UPSERT_CHUNK = 200;
const NAME_MAX = 200;
const DESCRIPTION_MAX = 100_000;

// PostgreSQL rejects NUL and lone surrogates (sent by a board, or left by a cut inside a pair): drop both.
const clip = (text: string, max: number) =>
  text.replace(/\u0000|[\ud800-\udfff]/gu, "").trim().slice(0, max).replace(/[\ud800-\udbff]$/u, "");

/** Cleans what can be cleaned, then validates; undefined when the job still does not fit the contract. */
export function toStorableJob(job: SourcedJob) {
  const parsed = SourcedJobSchema.safeParse({
    ...job,
    title: clip(job.title, NAME_MAX),
    company: clip(job.company, NAME_MAX),
    location: job.location === null ? null : clip(job.location, NAME_MAX) || null,
    externalId: clip(job.externalId, NAME_MAX),
    // The contract needs some text; a posting with none still has its title.
    descriptionText: clip(job.descriptionText, DESCRIPTION_MAX) || clip(job.title, NAME_MAX),
    acceptedTimezones: job.acceptedTimezones.map((zone) => clip(zone, NAME_MAX))
  });
  return parsed.success ? parsed.data : undefined;
}

interface JobRow {
  id: string;
  title: string;
  description_text: string;
  location: string | null;
  remote_policy: IndexedJob["remotePolicy"];
  salary: IndexedJob["salary"];
  accepted_countries: string[];
}

const MATCHABLE_COLUMNS = "id, title, description_text, location, remote_policy, salary, accepted_countries";

const toIndexed = (row: JobRow): IndexedJob => ({
  id: row.id,
  title: row.title,
  descriptionText: row.description_text,
  location: row.location,
  remotePolicy: row.remote_policy,
  salary: row.salary,
  acceptedCountries: row.accepted_countries
});

export function createPgJobIndex(pool: Pick<Pool, "query" | "connect">): JobIndex {
  return {
    async addCompanies(companies) {
      if (companies.length === 0) return;
      await pool.query(
        `INSERT INTO companies (source, slug, name)
         SELECT source, slug, name FROM jsonb_to_recordset($1) AS c(source text, slug text, name text)
         ON CONFLICT (source, slug) DO NOTHING`,
        [JSON.stringify(companies)]
      );
    },

    async companyIds() {
      const { rows } = await pool.query<{ id: string }>("SELECT id FROM companies ORDER BY id");
      return rows.map(({ id }) => id);
    },

    async company(companyId) {
      const { rows } = await pool.query<{ id: string; source: string; slug: string; name: string }>(
        "SELECT id, source, slug, name FROM companies WHERE id = $1",
        [companyId]
      );
      return rows[0];
    },

    async recordScan(companyId, jobs) {
      const storable = new Map<string, NonNullable<ReturnType<typeof toStorableJob>>>();
      let skipped = 0;
      for (const job of jobs) {
        const clean = toStorableJob(job);
        // A board can list one posting twice; the last one wins.
        if (clean?.externalId) storable.set(clean.externalId, clean);
        else skipped++;
      }
      const all = [...storable.values()];
      if (jobs.length > 0 && all.length === 0) throw new Error(`None of the ${jobs.length} jobs fit the contract.`);
      return inTransaction(pool, async (client) => {
        // A closed job the board lists again counts as new, so it is matched again.
        const reopened = await client.query<{ id: string }>(
          "SELECT id FROM jobs WHERE company_id = $1 AND closed AND external_id = ANY($2::text[])",
          [companyId, [...storable.keys()]]
        );
        const newJobIds = reopened.rows.map(({ id }) => id);
        for (let start = 0; start < all.length; start += UPSERT_CHUNK) {
          const chunk = all.slice(start, start + UPSERT_CHUNK).map((job) => ({
            external_id: job.externalId,
            source: job.source,
            title: job.title,
            company: job.company,
            location: job.location,
            remote_policy: job.remotePolicy,
            salary: job.salary,
            url: job.url,
            accepted_countries: job.acceptedCountries,
            accepted_timezones: job.acceptedTimezones,
            description_text: job.descriptionText
          }));
          const { rows } = await client.query<{ id: string; inserted: boolean }>(
            `INSERT INTO jobs (company_id, external_id, source, title, company, location, remote_policy, salary, url,
                               accepted_countries, accepted_timezones, description_text)
             SELECT $1, j.* FROM jsonb_to_recordset($2) AS j(
               external_id text, source text, title text, company text, location text, remote_policy text, salary jsonb,
               url text, accepted_countries text[], accepted_timezones text[], description_text text)
             ON CONFLICT (company_id, external_id) DO UPDATE SET
               source = EXCLUDED.source, title = EXCLUDED.title, company = EXCLUDED.company, location = EXCLUDED.location,
               remote_policy = EXCLUDED.remote_policy, salary = EXCLUDED.salary, url = EXCLUDED.url,
               accepted_countries = EXCLUDED.accepted_countries, accepted_timezones = EXCLUDED.accepted_timezones,
               description_text = EXCLUDED.description_text, last_seen_at = now(), closed = false
             RETURNING id, (xmax = 0) AS inserted`,
            [companyId, JSON.stringify(chunk)]
          );
          newJobIds.push(...rows.filter(({ inserted }) => inserted).map(({ id }) => id));
        }
        // A job the board no longer lists has closed.
        await client.query("UPDATE jobs SET closed = true WHERE company_id = $1 AND NOT closed AND NOT (external_id = ANY($2::text[]))", [
          companyId,
          [...storable.keys()]
        ]);
        await client.query("UPDATE companies SET last_scanned_at = now() WHERE id = $1", [companyId]);
        return { newJobIds, skipped };
      });
    },

    async openJobs(afterId, limit) {
      const { rows } = await pool.query<JobRow>(
        `SELECT ${MATCHABLE_COLUMNS} FROM jobs WHERE NOT closed AND ($1::uuid IS NULL OR id > $1) ORDER BY id LIMIT $2`,
        [afterId, limit]
      );
      return rows.map(toIndexed);
    },

    async openJobsById(jobIds) {
      const { rows } = await pool.query<JobRow>(`SELECT ${MATCHABLE_COLUMNS} FROM jobs WHERE NOT closed AND id = ANY($1::uuid[])`, [jobIds]);
      return rows.map(toIndexed);
    }
  };
}
