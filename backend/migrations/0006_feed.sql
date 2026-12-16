-- Up Migration
-- The shared job index: public postings, scanned once whoever they match.
CREATE TABLE companies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source text NOT NULL,
  slug text NOT NULL,
  name text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  last_scanned_at timestamptz,
  UNIQUE (source, slug)
);

-- Values are validated against the contract's JobDtoSchema before they are written.
CREATE TABLE jobs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  company_id uuid NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
  external_id text NOT NULL,
  source text NOT NULL,
  title text NOT NULL,
  company text NOT NULL,
  location text,
  remote_policy text NOT NULL,
  salary jsonb,
  url text NOT NULL,
  accepted_countries text[] NOT NULL DEFAULT '{}',
  accepted_timezones text[] NOT NULL DEFAULT '{}',
  description_text text NOT NULL,
  first_seen_at timestamptz NOT NULL DEFAULT now(),
  last_seen_at timestamptz NOT NULL DEFAULT now(),
  closed boolean NOT NULL DEFAULT false,
  -- Set when a job is new, edited or reopened; cleared once its matches are written, so a failed match is retried.
  match_due_at timestamptz DEFAULT now(),
  -- The transaction that last made it new, edited or reopened. A full match whose snapshot does not see that transaction
  -- read the job before the change, so it leaves the job to job matching. A transaction id, unlike a time, follows commit order.
  changed_xid xid8 NOT NULL DEFAULT pg_current_xact_id(),
  UNIQUE (company_id, external_id)
);
CREATE INDEX jobs_open ON jobs (id) WHERE NOT closed;
CREATE INDEX jobs_match_due ON jobs (match_due_at) WHERE match_due_at IS NOT NULL;

-- One user's matches, at most 500, from the stage-1 matcher. `reasons` holds the contract's matchReasons.
-- The feed orders a user's rows by score and the job's first_seen_at; 500 rows sort without an index of their own.
CREATE TABLE feed_matches (
  user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  job_id uuid NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
  score smallint NOT NULL CHECK (score BETWEEN 0 AND 100),
  reasons jsonb NOT NULL CHECK (jsonb_typeof(reasons) = 'array'),
  matched_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, job_id)
);
CREATE INDEX feed_matches_job ON feed_matches (job_id);

-- matched_version: the preferences' updated_at the last full match used. Another value means matching.
-- opened_at: when the feed's first page was last fetched, for the new count.
CREATE TABLE feed_state (
  user_id uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
  matched_version timestamptz,
  opened_at timestamptz
);

GRANT SELECT, INSERT, UPDATE, DELETE ON companies, jobs, feed_matches, feed_state TO jobflow_app;

-- Down Migration
DROP TABLE feed_state;
DROP TABLE feed_matches;
DROP TABLE jobs;
DROP TABLE companies;
