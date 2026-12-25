import type { PushMessage } from "./push.js";
import type { Account, SessionId, UserId, VerifiedIdentity } from "./identity.js";
import type { MatchableJob, MatchPreferences, MatchReason } from "./matcher.js";

/** Checks an identity provider's ID token, such as Firebase's. */
export interface IdentityVerifier {
  /** Throws InvalidTokenError or AuthUnavailableError. */
  verify(idToken: string): Promise<VerifiedIdentity>;
}

/** The backend's own short-lived bearer tokens. */
export interface AccessTokens {
  readonly expiresInSeconds: number;
  issue(userId: UserId, sessionId: SessionId): Promise<string>;
  /** Checks only the token itself, not whether its session still holds. Throws InvalidTokenError. */
  verify(token: string): Promise<{ readonly userId: UserId; readonly sessionId: SessionId }>;
}

/** A refresh token is only ever seen here as its SHA-256. */
export interface SessionRepository {
  /** Creates a guest, its session and its first refresh token, all or nothing. */
  startGuest(tokenHash: Buffer): Promise<{ readonly account: Account; readonly sessionId: SessionId }>;
  start(userId: UserId, tokenHash: Buffer): Promise<SessionId>;
  /**
   * The live session holding this refresh token: not revoked, and its user neither deleted nor merged. Records the
   * session as used, to the day.
   */
  useRefreshToken(tokenHash: Buffer): Promise<{ readonly userId: UserId; readonly sessionId: SessionId } | undefined>;
  /** Idempotent. */
  revoke(sessionId: SessionId, reason: "logout"): Promise<void>;
  /** The account, when the session is live and its user is neither deleted nor merged. One query. */
  findActive(sessionId: SessionId, userId: UserId): Promise<Account | undefined>;
}

export interface UserRepository {
  /** The member with this provider subject, created on first sight. A deleted member comes back deleted, never revived. */
  findOrCreateMember(subject: string): Promise<Account & { readonly deleted: boolean }>;
  /**
   * Moves the data of the guest whose refresh token has this hash to this member, closes
   * the guest and revokes its sessions, all or nothing. True when the data is in this member now,
   * also on a retry. False, with nothing changed, for any other token.
   */
  mergeGuest(guestTokenHash: Buffer, memberId: UserId): Promise<boolean>;
  /**
   * Closes at most `limit` guests whose session was not used for `idleDays`: their tokens stop working at once. Returns
   * how many: fewer than `limit` means there are no more.
   * Never a member, nor a guest whose merge or refresh got there first.
   */
  closeIdleGuests(idleDays: number, limit: number): Promise<number>;
  /**
   * One step of deleting closed guests for good, at most `maxRows` rows per statement. `removed` counts the guests that
   * are gone completely. Call again until `finished`.
   */
  purgeClosedGuests(maxRows: number): Promise<{ readonly removed: number; readonly finished: boolean }>;
}

export interface DeviceRepository {
  /** Removes this user's row only. Another user's row with the same installation id stays. */
  remove(userId: UserId, installationId: string): Promise<void>;
  /**
   * Stores this installation's token for the user. Other users' rows with the same token go, since only one phone
   * holds it, and the user keeps at most `max` devices, the least recently registered going first.
   */
  upsert(userId: UserId, installationId: string, fcmToken: string, max: number): Promise<void>;
  /** The user's FCM tokens. */
  tokens(userId: UserId): Promise<string[]>;
  /** Forgets a token FCM no longer accepts, whoever it was registered for. */
  removeToken(fcmToken: string): Promise<void>;
}

/** Stores each user's preferences as one document. The HTTP layer validates it with the contract. */
export interface PreferencesRepository {
  /** Undefined until the user first saves. */
  find(userId: UserId): Promise<unknown>;
  /** Returns the saved version: its `updated_at` as text, the version full matching records. */
  replace(userId: UserId, preferences: object): Promise<string>;
}

/** A job as a source states it, before the index gives it an id. */
export interface SourcedJob {
  readonly source: string;
  readonly externalId: string;
  readonly title: string;
  readonly company: string;
  readonly location: string | null;
  readonly remotePolicy: MatchableJob["remotePolicy"];
  readonly salary: MatchableJob["salary"];
  readonly url: string;
  readonly acceptedCountries: readonly string[];
  readonly acceptedTimezones: readonly string[];
  readonly descriptionText: string;
}

/** Why a board could not be scanned. The code goes to the log; it never holds posting content. */
export class SourceError extends Error {
  constructor(
    readonly code: string,
    message: string
  ) {
    super(message);
    this.name = "SourceError";
  }
}

/** One provider's public job board, such as Greenhouse's. Throws when the board cannot be read. */
export interface JobSource {
  /** `dropped` counts the postings the board listed in a shape this adapter cannot read. */
  fetchJobs(slug: string, companyName: string, signal: AbortSignal): Promise<{ readonly jobs: SourcedJob[]; readonly dropped: number }>;
}

export interface Company {
  readonly id: string;
  readonly source: string;
  readonly slug: string;
  readonly name: string;
}

export interface IndexedJob extends MatchableJob {
  readonly id: string;
  /** When the index first saw the job, in microseconds since 1970: equal scores rank the newest first. */
  readonly firstSeenUs: number;
}

/** A job waiting to be matched, and the mark that says so: only that mark is cleared once its matches are written. */
export interface DueJob {
  readonly job: IndexedJob;
  readonly dueAt: string;
}

/** The shared job index. Jobs are public postings, not user data. */
export interface JobIndex {
  /** Adds the companies the index does not have yet. */
  addCompanies(companies: readonly Omit<Company, "id">[]): Promise<void>;
  companyIds(): Promise<string[]>;
  company(companyId: string): Promise<Company | undefined>;
  /**
   * Validates each job against the contract and skips the ones that fail, upserts the rest,
   * closes the company's open jobs that are not among them, and records the scan time, all or
   * nothing. New, edited and reopened jobs are marked to be matched; `toMatch` counts them.
   */
  recordScan(companyId: string, jobs: readonly SourcedJob[]): Promise<{ readonly toMatch: number; readonly skipped: number }>;
  /** Open jobs in id order, after `afterId`. */
  openJobs(afterId: string | null, limit: number): Promise<IndexedJob[]>;
  /**
   * Counts as seen by every full match the change markers a logical restore (pg_dump) carried over from another
   * cluster, whose transaction ids run ahead of this one's. Run before any matching, as the worker does at start.
   */
  forgetRestoredChanges(): Promise<void>;
  /** Open jobs marked to be matched, oldest mark first. */
  dueJobs(limit: number): Promise<DueJob[]>;
  /** Clears these marks, unless a scan has marked the job again since. */
  markMatched(due: readonly DueJob[]): Promise<void>;
}

export interface MatchRow {
  readonly jobId: string;
  readonly score: number;
  readonly reasons: readonly MatchReason[];
}

/** When a full match read the preferences: the database's time and snapshot, as text. */
export interface MatchRead {
  readonly readAt: string;
  readonly snapshot: string;
}

/** Each user's matches. `version` is the preferences' updated_at, as text, so no precision is lost. */
export interface MatchStore {
  /** Active users whose last full match used other preferences than the ones saved. */
  pendingUsers(limit: number): Promise<{ readonly userId: UserId; readonly version: string }[]>;
  /**
   * Undefined when the user has none or is not active. `preferences` is undefined when the stored document is not valid.
   * `matched` says this version's full match is already done. `readAt` and `snapshot` are the database's time and
   * snapshot of this read, as text: a full match hands them back to `replaceMatches`.
   */
  preferences(userId: UserId): Promise<(MatchRead & { readonly preferences: MatchPreferences | undefined; readonly version: string; readonly matched: boolean }) | undefined>;
  /** Every active user with valid preferences. */
  allPreferences(): Promise<{ readonly userId: UserId; readonly version: string; readonly preferences: MatchPreferences }[]>;
  /**
   * Replaces the user's matches from before `read`, keeping when each one was first matched, and records the version.
   * Matches written after `read`, by job matching running meanwhile, stay, and jobs whose last change `read`'s snapshot
   * does not see are left to job matching. Writes nothing, and returns false, when `version` is no longer saved.
   */
  replaceMatches(userId: UserId, version: string, read: MatchRead, matches: readonly MatchRow[]): Promise<boolean>;
  /**
   * For these jobs and these users, as of their preferences `version`, makes `rows` the whole of their matches: a row
   * that still matches keeps when it was first matched, and one that no longer does goes. Users who have saved other
   * preferences since are left to their full match. Then trims each user to the cap.
   */
  /**
   * The users to alert after a scan, as of `at`: those with a device and a match on an open job that arrived after
   * both their last alert and their last look at the feed. `count` is every unseen match on an open job, the feed's
   * newCount, since the alert replaces the one before it. Changes nothing; `markAlerted` records the alerts.
   */
  newMatchAlerts(): Promise<{ readonly at: string; readonly alerts: { readonly userId: UserId; readonly count: number }[] }>;
  /** Records the users as alerted up to `at`, the time `newMatchAlerts` returned. */
  markAlerted(userIds: readonly UserId[], at: string): Promise<void>;
  writeJobMatches(
    jobIds: readonly string[],
    users: readonly { readonly userId: UserId; readonly version: string }[],
    rows: readonly (MatchRow & { readonly userId: UserId })[],
    cap: number
  ): Promise<void>;
}

/** Where a feed page ends: the last row's sort key. `firstSeenMicros` is the job's, in microseconds since 1970, as text. */
export interface FeedCursor {
  readonly score: number;
  readonly firstSeenMicros: string;
  readonly jobId: string;
}

export interface FeedRow {
  /** The job in the contract's JobSummaryDto shape; the HTTP layer validates it. */
  readonly job: Readonly<Record<string, unknown>>;
  readonly score: number;
  readonly reasons: readonly MatchReason[];
  readonly matchedAt: Date;
  readonly trackerStatus: TrackerStatus | null;
  readonly cursor: FeedCursor;
}

export interface FeedOverview {
  readonly newCount: number;
  readonly totalCount: number;
  readonly jobsConsidered: number;
  readonly lastScanAt: Date | null;
}

/** Reads one user's feed. Every query is scoped to the user id it is given. */
export interface FeedReader {
  /** Matches on open jobs, best first, then the newest job, after `after`. */
  page(userId: UserId, after: FeedCursor | null, limit: number): Promise<FeedRow[]>;
  /** Whether the matcher is behind the saved preferences. With `open`, also the overview; with `markSeen` as well, records the feed as opened. */
  status(userId: UserId, open: boolean, markSeen: boolean): Promise<{ readonly matching: boolean; readonly overview: FeedOverview | null }>;
  /** A job in the contract's JobDto shape, open or closed, or undefined. Jobs are public postings, not user data. */
  job(jobId: string): Promise<Readonly<Record<string, unknown>> | undefined>;
}

export type TrackerStatus = "applied" | "interview" | "rejected" | "skipped";

export interface TrackerRow {
  /** The job in the contract's JobSummaryDto shape; the HTTP layer validates it. */
  readonly job: Readonly<Record<string, unknown>>;
  readonly status: TrackerStatus;
  readonly updatedAt: Date;
}

/** Microseconds as text: a Date holds only milliseconds, and a cursor must match the stored value exactly. */
export interface TrackerCursor {
  readonly updatedAtMicros: string;
  readonly jobId: string;
}

/** Reads and writes one user's job marks. Every query is scoped to the user id it is given. */
export interface TrackerRepository {
  /** Stores the mark if newer. Returns the stored row, null if it is a removal, undefined if the job does not exist. */
  mark(userId: UserId, jobId: string, status: TrackerStatus | null, updatedAt: Date): Promise<TrackerRow | null | undefined>;
  /** Marked jobs, newest change first, after `after`; removals left out. */
  page(userId: UserId, after: TrackerCursor | null, limit: number): Promise<(TrackerRow & { cursor: TrackerCursor })[]>;
}

/** Sends one push to one device. Throws on a failure worth retrying (rate limit, server error, network). */
export interface PushSender {
  send(token: string, message: PushMessage): Promise<"sent" | "invalid-token">;
}

/**
 * The key service that wraps each CV's data key. The result is opaque: which key wrapped it is the adapter's
 * business, inside those bytes. Both calls bind the user id, so a wrapped key moved to another user does not unwrap.
 */
export interface KeyManager {
  wrap(key: Buffer, userId: UserId): Promise<Buffer>;
  /** Throws when the bytes were not wrapped for this user, or were changed. */
  unwrap(wrapped: Buffer, userId: UserId): Promise<Buffer>;
}

/** A CV as stored: nothing here is readable without the key service. */
export interface SealedCv {
  readonly wrappedKey: Buffer;
  readonly nonce: Buffer;
  readonly ciphertext: Buffer;
}

export interface CvStore {
  find(userId: UserId): Promise<(SealedCv & { readonly updatedAt: Date }) | undefined>;
  /** Replaces the user's CV. The last write to arrive wins. Returns when it was stored. */
  replace(userId: UserId, cv: SealedCv): Promise<Date>;
}

/** Reads the text of a PDF somewhere a hostile file can do no harm. */
export interface CvExtractor {
  /** Throws CvUnreadableError when no text comes out, ExtractorUnavailableError when it is busy or down. */
  extract(pdf: Buffer): Promise<string>;
}
