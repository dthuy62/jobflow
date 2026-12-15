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
  /** The live session holding this refresh token: not revoked, and its user neither deleted nor merged. */
  findByRefreshToken(tokenHash: Buffer): Promise<{ readonly userId: UserId; readonly sessionId: SessionId } | undefined>;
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
}

export interface DeviceRepository {
  /** Removes this user's row only. Another user's row with the same installation id stays. */
  remove(userId: UserId, installationId: string): Promise<void>;
}

/** Stores each user's preferences as one document. The HTTP layer validates it with the contract. */
export interface PreferencesRepository {
  /** Undefined until the user first saves. */
  find(userId: UserId): Promise<unknown>;
  replace(userId: UserId, preferences: object): Promise<void>;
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
   * nothing. Returns the ids of the jobs that are new to the index.
   */
  recordScan(companyId: string, jobs: readonly SourcedJob[]): Promise<{ readonly newJobIds: string[]; readonly skipped: number }>;
  /** Open jobs in id order, after `afterId`. */
  openJobs(afterId: string | null, limit: number): Promise<IndexedJob[]>;
  /** The open ones among these. */
  openJobsById(jobIds: readonly string[]): Promise<IndexedJob[]>;
}

export interface MatchRow {
  readonly jobId: string;
  readonly score: number;
  readonly reasons: readonly MatchReason[];
}

/** Each user's matches. `version` is the preferences' updated_at, as text, so no precision is lost. */
export interface MatchStore {
  /** Active users whose last full match used other preferences than the ones saved. */
  pendingUsers(limit: number): Promise<{ readonly userId: UserId; readonly version: string }[]>;
  /**
   * Undefined when the user has none or is not active. `preferences` is undefined when the stored document is not valid.
   * `matched` says this version's full match is already done. `readAt` is the database's time of this read, as text.
   */
  preferences(userId: UserId): Promise<
    { readonly preferences: MatchPreferences | undefined; readonly version: string; readonly matched: boolean; readonly readAt: string } | undefined
  >;
  /** Every active user with valid preferences. */
  allPreferences(): Promise<{ readonly userId: UserId; readonly version: string; readonly preferences: MatchPreferences }[]>;
  /**
   * Replaces the user's matches from before `since`, keeping when each one was first matched, and records the version.
   * Matches added after `since`, by a scan running meanwhile, stay.
   */
  replaceMatches(userId: UserId, version: string, since: string, matches: readonly MatchRow[]): Promise<void>;
  /** Adds matches made from preferences `version`, skipping users who have saved others since, then trims each user to the cap. */
  addMatches(rows: readonly (MatchRow & { readonly userId: UserId; readonly version: string })[], cap: number): Promise<void>;
}

/** Where a feed page ends: the last row's sort key. `matchedAtMicros` is microseconds since 1970, as text. */
export interface FeedCursor {
  readonly score: number;
  readonly matchedAtMicros: string;
  readonly jobId: string;
}

export interface FeedRow {
  /** The job in the contract's JobSummaryDto shape; the HTTP layer validates it. */
  readonly job: Readonly<Record<string, unknown>>;
  readonly score: number;
  readonly reasons: readonly MatchReason[];
  readonly matchedAt: Date;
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
  /** Matches on open jobs, best first, then newest, after `after`. */
  page(userId: UserId, after: FeedCursor | null, limit: number): Promise<FeedRow[]>;
  /** Whether the matcher is behind the saved preferences. With `open`, also the overview, and records the feed as opened. */
  status(userId: UserId, open: boolean): Promise<{ readonly matching: boolean; readonly overview: FeedOverview | null }>;
  /** A job in the contract's JobDto shape, open or closed, or undefined. Jobs are public postings, not user data. */
  job(jobId: string): Promise<Readonly<Record<string, unknown>> | undefined>;
}
