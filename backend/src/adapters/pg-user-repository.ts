import type { Pool } from "pg";
import type { UserId } from "../core/identity.js";
import type { KeyManager, UserRepository } from "../core/ports.js";
import { mergeGuestCv } from "./pg-cv-store.js";
import { mergeGuestFeed } from "./pg-match-store.js";
import { mergeGuestTracker } from "./pg-tracker-repository.js";
import { mergeGuestPreferences } from "./pg-preferences-repository.js";
import { inTransaction, type Queryable } from "./pg-transaction.js";

interface MemberRow {
  readonly id: string;
  readonly created_at: Date;
  readonly deleted_at: Date | null;
}

const toMember = ({ id, created_at, deleted_at }: MemberRow) => ({
  userId: id as UserId,
  isAnonymous: false,
  createdAt: created_at,
  deleted: deleted_at !== null
});

export type GuestMergeStep = (client: Queryable, guestId: string, memberId: string) => Promise<unknown>;

/**
 * One step per table with user data, run inside the merge's transaction. Add a table here when it
 * ships. Tracker marks combine, and for the same job the newer wins, a removal included. The CV's step needs the key
 * service, so it joins in `guestMergeSteps`.
 */
export const GUEST_MERGE_STEPS: readonly GuestMergeStep[] = [
  // An FCM token belongs to a phone and a user. The member's app registers its own.
  (client, guestId) => client.query("DELETE FROM devices WHERE user_id = $1", [guestId]),
  mergeGuestPreferences,
  mergeGuestFeed,
  mergeGuestTracker
];

/** Every step, for a server that signs users in. */
export const guestMergeSteps = (keys: KeyManager): readonly GuestMergeStep[] => [...GUEST_MERGE_STEPS, mergeGuestCv(keys)];

/**
 * Tables emptied before the users row goes; the rest are a few rows per user and cascade with it. Add a table here when a
 * user can have many rows in it.
 */
const PURGED_FIRST = ["feed_matches", "tracker_entries"] as const;
/** Guests purged together. Finished before the next ones start, so no step reads again past all the rows deleted so far. */
const PURGED_TOGETHER = 20;
/** The next guests closed by the clean-up. A merged guest keeps its row: its merged_into answers a sign-in's retry. */
const NEXT_CLOSED_GUESTS = `SELECT id FROM users WHERE auth_subject IS NULL AND deleted_at IS NOT NULL AND merged_into IS NULL ORDER BY id LIMIT ${PURGED_TOGETHER}`;

export function createPgUserRepository(pool: Pick<Pool, "query" | "connect">, guestMergeSteps = GUEST_MERGE_STEPS): UserRepository {
  return {
    async findOrCreateMember(subject) {
      // Reads first, so a returning member's sign-in writes nothing to users.
      const existing = await pool.query<MemberRow>("SELECT id, created_at, deleted_at FROM users WHERE auth_subject = $1", [subject]);
      const [found] = existing.rows;
      if (found) return toMember(found);
      // DO UPDATE, not DO NOTHING, so a parallel first sign-in still gets the row back.
      const created = await pool.query<MemberRow>(
        `INSERT INTO users (auth_subject) VALUES ($1)
         ON CONFLICT (auth_subject) DO UPDATE SET auth_subject = EXCLUDED.auth_subject
         RETURNING id, created_at, deleted_at`,
        [subject]
      );
      const [row] = created.rows;
      if (!row) throw new Error("The member upsert returned no row.");
      return toMember(row);
    },

    mergeGuest: (guestTokenHash, memberId) =>
      inTransaction(pool, async (client, rollback) => {
        const owner = await client.query<{ user_id: string; revoked: boolean }>(
          "SELECT user_id, revoked_at IS NOT NULL AS revoked FROM sessions WHERE refresh_token_hash = $1",
          [guestTokenHash]
        );
        const [token] = owner.rows;
        if (!token) return rollback(false);
        // Locks the guest, so a parallel retry or another member waits here and then sees merged_into.
        const users = await client.query<{ id: string; auth_subject: string | null; deleted_at: Date | null; merged_into: string | null }>(
          "SELECT id, auth_subject, deleted_at, merged_into FROM users WHERE id = $1 FOR UPDATE",
          [token.user_id]
        );
        const [guest] = users.rows;
        if (!guest) return rollback(false);
        // A retry after a merge into this member gets the same answer.
        if (guest.deleted_at !== null) return rollback(guest.merged_into === memberId);
        // Only a guest's data moves: a member's token, or the member's own, merges nothing.
        if (guest.auth_subject !== null || guest.id === memberId) return rollback(false);
        // A revoked session merges nothing, though a retry after this member's merge answered above.
        if (token.revoked) return rollback(false);
        // Waits for anything closing this member. A closed member must not take the guest's data.
        const member = await client.query<{ deleted_at: Date | null }>("SELECT deleted_at FROM users WHERE id = $1 FOR SHARE", [memberId]);
        if (member.rows[0]?.deleted_at !== null) return rollback(false);
        for (const step of guestMergeSteps) await step(client, guest.id, memberId);
        await client.query("UPDATE users SET deleted_at = now(), merged_into = $2 WHERE id = $1", [guest.id, memberId]);
        await client.query("UPDATE sessions SET revoked_at = now(), revoked_reason = 'merged' WHERE user_id = $1 AND revoked_at IS NULL", [guest.id]);
        return true;
      }),

    async closeIdleGuests(idleDays, limit) {
      // A guest has one session. Locking it re-checks last_used_at, so a guest that came back since is kept. One day more
      // than asked, because last_used_at can be a day behind the last use.
      const { rowCount } = await pool.query(
        `WITH idle AS (
           SELECT u.id FROM users u JOIN sessions s ON s.user_id = u.id
           WHERE u.auth_subject IS NULL AND u.deleted_at IS NULL AND s.last_used_at < now() - make_interval(days => $1::int + 1)
           LIMIT $2 FOR UPDATE OF u, s SKIP LOCKED
         )
         UPDATE users SET deleted_at = now() FROM idle WHERE users.id = idle.id`,
        [idleDays, limit]
      );
      return rowCount ?? 0;
    },

    async purgeClosedGuests(maxRows) {
      // First, and locked in id order, both as matching does: it locks the preferences before it writes matches. So the two
      // cannot wait for each other, and matching leaves these guests alone from here on.
      await pool.query(
        `DELETE FROM preferences WHERE user_id = ANY (ARRAY(
           SELECT p.user_id FROM (${NEXT_CLOSED_GUESTS}) guest JOIN preferences p ON p.user_id = guest.id ORDER BY p.user_id FOR UPDATE OF p
         ))`
      );
      // LATERAL and the primary key's order make each guest an index read. A plain join may scan the whole table instead.
      for (const table of PURGED_FIRST) {
        const { rowCount } = await pool.query(
          `DELETE FROM ${table} WHERE ctid = ANY (ARRAY(
             SELECT t.ctid FROM (${NEXT_CLOSED_GUESTS}) guest
             CROSS JOIN LATERAL (SELECT ctid FROM ${table} WHERE user_id = guest.id ORDER BY job_id LIMIT $1) t LIMIT $1
           ))`,
          [maxRows]
        );
        if (rowCount === maxRows) return { removed: 0, finished: false };
      }
      const { rowCount } = await pool.query(`DELETE FROM users WHERE id = ANY (ARRAY(${NEXT_CLOSED_GUESTS}))`);
      return { removed: rowCount ?? 0, finished: rowCount !== PURGED_TOGETHER };
    }
  };
}
