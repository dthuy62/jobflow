-- Up Migration
-- One row per user and job. status is NULL for a removal: the row stays as a tombstone, so an older mark
-- that arrives later cannot bring the job back.
CREATE TABLE tracker_entries (
  user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  job_id uuid NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
  status text CHECK (status IN ('applied', 'interview', 'rejected', 'skipped')),
  updated_at timestamptz NOT NULL,
  PRIMARY KEY (user_id, job_id)
);
-- The tracker list: marked jobs, newest change first.
CREATE INDEX tracker_entries_list ON tracker_entries (user_id, updated_at DESC, job_id DESC) WHERE status IS NOT NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON tracker_entries TO jobflow_app;

-- Down Migration
DROP TABLE tracker_entries;
