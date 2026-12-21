import type { Pool } from "pg";
import type { PreferencesRepository } from "../core/ports.js";
import type { GuestMergeStep } from "./pg-user-repository.js";

export function createPgPreferencesRepository(pool: Pick<Pool, "query">): PreferencesRepository {
  return {
    async find(userId) {
      const { rows } = await pool.query<{ data: unknown }>("SELECT data FROM preferences WHERE user_id = $1", [userId]);
      return rows[0]?.data;
    },
    async replace(userId, preferences) {
      const { rows } = await pool.query<{ version: string }>(
        `INSERT INTO preferences (user_id, data) VALUES ($1, $2)
         ON CONFLICT (user_id) DO UPDATE SET data = EXCLUDED.data, updated_at = now()
         RETURNING updated_at::text AS version`,
        [userId, JSON.stringify(preferences)]
      );
      return (rows[0] as { version: string }).version;
    }
  };
}

/**
 * Moves the guest's row to the member. The member's preferences keep, and the guest's only fill
 * gaps: each field of the member's that is an empty list or null takes the guest's value.
 */
export const mergeGuestPreferences: GuestMergeStep = (client, guestId, memberId) =>
  client.query(
    `WITH moved AS (DELETE FROM preferences WHERE user_id = $1 RETURNING data)
     INSERT INTO preferences (user_id, data) SELECT $2, data FROM moved
     ON CONFLICT (user_id) DO UPDATE SET
       data = (
         SELECT jsonb_object_agg(field.key, CASE WHEN field.value IN ('[]', 'null') THEN COALESCE(EXCLUDED.data -> field.key, field.value) ELSE field.value END)
         FROM jsonb_each(preferences.data) AS field
       ),
       updated_at = now()`,
    [guestId, memberId]
  );
