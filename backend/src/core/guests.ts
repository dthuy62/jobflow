import type { UserRepository } from "./ports.js";

/** Long enough for a break in a job search (owner, 2026-12-23). */
export const GUEST_IDLE_DAYS = 90;
/** Rows closed or deleted per statement. The size of one guest, or of the backlog, then never decides how long a statement runs. */
export const PURGE_ROWS = 5_000;

/**
 * Closes the idle guests, then deletes closed guests' data, in statements of at most `maxRows` rows. Each one commits on
 * its own, so a run that stops half-way loses nothing: the next one goes on from there, whatever it was stopped by.
 */
export async function removeIdleGuests(
  users: Pick<UserRepository, "closeIdleGuests" | "purgeClosedGuests">,
  signal: AbortSignal,
  maxRows = PURGE_ROWS
): Promise<{ readonly closed: number; readonly removed: number; readonly finished: boolean }> {
  let closed = 0;
  let step: number;
  do {
    step = await users.closeIdleGuests(GUEST_IDLE_DAYS, maxRows);
    closed += step;
  } while (step === maxRows && !signal.aborted);
  let removed = 0;
  let finished = false;
  while (!finished && !signal.aborted) {
    const purged = await users.purgeClosedGuests(maxRows);
    removed += purged.removed;
    finished = purged.finished;
  }
  return { closed, removed, finished };
}
