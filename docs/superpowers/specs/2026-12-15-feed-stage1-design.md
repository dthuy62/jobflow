# Hosted feed, stage 1: job index, matcher, feed

Issue #74. Builds the phase 2 feed from the
[hosted design](2026-11-02-jobflow-hosted-product-design.md) and the contract changes
the [UX design](2026-10-30-jobflow-ux-design.md#contract-changes-this-design-needs)
asks for. No AI: that is stage 3, in phase 3.

## Owner decisions (2026-12-15)

- **Sources:** the official public job-board APIs of Greenhouse, Lever and Ashby,
  polling the seed companies. More sources come in their own PRs, each after a terms
  check. The feed is tech-heavy at first; the design accepts that. SmartRecruiters and
  VietnamWorks came later: see "Vietnam sources and Vietnamese text".
- **Score:** feed rows carry a rule-based `matchScore` from 0 to 100, and the feed
  orders by it, then the newest job (first seen), then job id. `evaluation` is in the contract now and stays null until
  phase 3.
- **A board where nothing can be read closes nothing** (deliberate deviation from
  "skipped and counted" under Sources, kept by the owner on PR #76). When a board
  lists postings but every one fails to parse or fails the contract, the scan throws
  and changes nothing, as a failed fetch does. Why: that usually means the board
  changed its format, and closing all its jobs would empty them from every feed at
  once. The cost: a board whose only remaining posting is broken keeps its closed
  jobs open until the board changes. Unlisted postings are not counted as unreadable.

## Vietnam sources and Vietnamese text (owner, 2026-12-19)

The index had no job in Vietnam. Research: `reports/Matching job thị trường Việt Nam.md` (not in the repository).

- **SmartRecruiters** (public Posting API) joins the sources. A slug may name a country after a colon
  (`BoschGroup:vn`), so a global employer is read for one country. The list carries no description, only labels.
- **Development only**, decided by the owner without a terms check, scanned when `JOBFLOW_ENV` is not
  `production`: VietnamWorks' job search, the undocumented API its own site calls (owner, 2026-12-20; at first its
  job sitemap, which names no employer). It gives employer, cities, visible salary and description; the recruiter's
  name and email it also returns are never kept. Re-check before any public release.

## Countries read from the location (measured, 2026-12-20)

Measured on the development index (17,784 open jobs) with the saved preferences: for roles `AI`, country `VN`,
location `Đà Nẵng`, 51 jobs matched and 1 was in Da Nang. The other 50 were remote jobs elsewhere: Ashby and
Greenhouse (8,855 jobs) state no country, so `countries` read every one as unknown.

- Ashby and Greenhouse jobs take their accepted countries from the location text: a country's English name, or
  `US`, `USA`, `UK` in capitals ("Remote (United States)", "London, UK", "Da Nang, Vietnam").
- A wrong or partial country hides the job from users elsewhere, so when in doubt the job stays unknown: a place
  naming no country ("San Francisco, CA", "Remote, Global"); a list where any place names none ("San Francisco, CA;
  London, UK"); a town in a US state, whatever it is named after ("Lebanon, NH"). Georgia and Jersey are never read
  as countries. Where Lever and SmartRecruiters state a country, the text agrees on all 898 jobs it reads.
- Result: jobs with no country fall from 8,855 to 4,018, and the 51 matches above to 25. The other preferences
  keep their matches. Still unknown: a city alone ("London", "Paris"), a US state code, and a region ("AMER", "EMEA").
- VietnamWorks: a job whose employer left its name empty is kept as "Unnamed employer" (25 jobs), and a link
  with an underscore is accepted (3 jobs). These were the 28 jobs each scan skipped.
- **Workday** was allowed too, but its career-site JSON answers 429 to a server client that names itself, so it is
  not used: getting past that would mean posing as a browser.
- Not used: LinkedIn, Facebook groups, Google Jobs, and partnerships with Vietnamese job boards.
- The cap per board is 10,000 postings: VietnamWorks lists about 7,600.

**Matcher.** Text is folded before matching: lower case, no marks on Latin letters (other scripts keep theirs), đ as d, so "Hà Nội" matches "Ha Noi". A location
also matches the province's other names (HCM, HCMC, Saigon, Thành phố Hồ Chí Minh); a current province matches the
provinces merged into it on 2025-07-01, and a former one (Bình Dương) matches itself and the province it is now part
of, not the provinces merged with it. A trailing "Province" or "Việt Nam" is not part of a place's name; "City" is
not either for a province or a place said to be in Vietnam, but stays elsewhere ("Mexico City"). A role naming a family of titles matches the family: "Android engineer" is
"android" plus any of engineer, developer, lập trình viên; "tester" is software testing only, because "QA" and "QC"
alone are as often a factory's quality control, and bare "kiem thu" is left out because, folded, it is also
"kiêm thủ quỹ". Seniority also reads Vietnamese words and "fresher" (junior). Keywords and exclusions are folded but
take no families. The vocabulary is in `core/vocabulary.ts`.

## Contract (additive; the app ignores unknown keys)

- `FeedItemDto`: `matchScore`, `matchReasons` (`code` and `values`), `evaluation`
  (null for now). `reasons`, English sentences, stays for older builds.
- `FeedPageDto`: `state` (`ready` or `matching`) and `overview` (new count, total
  count, jobs considered, last scan time) on the first page only.
- `EvaluationDto`: `failureCode`, present exactly when the stage is `failed`.

## Builder's calls

**Job index.** `companies` (source, slug, name, last scan) and `jobs` (the JobDto
fields, unique per company and external id). The seed is
`backend/src/adapters/sources/seed-companies.ts`: the Greenhouse, Lever and Ashby companies of
the vendored example portals list, plus employers hiring in Vietnam (see "Vietnam sources and
Vietnamese text"); the worker adds new entries at start. A company whose source is switched off
lists nothing, so its jobs close. Jobs are
public postings, so any signed-in user may read any job.

**Sources.** One `JobSource` adapter per provider, written here: the vendored code is
read as reference only, never imported or run. Each calls one fixed API host with the
company slug, so no user input picks a host. A response has a 15 s timeout and a
32 MiB cap (large boards with descriptions run to about 11 MiB). SmartRecruiters list pages, which carry no
descriptions, are capped at 4 MiB each, and a posting with a field over 1,000 characters is dropped. HTML descriptions go through `htmlToText` from `@jobflow/safety`. Every
job is validated against the contract's `JobDtoSchema` before it is stored; one that
still fails is skipped and counted in the log, never stored.

**Scans.** A cron job twice a day, at 06:00 and 14:00 Vietnam time (owner, 2026-12-20:
postings stay open for days or weeks; see the FCM push design), queues one scan per
company, keyed by company and hour, so a slow run cannot pile up. A scan upserts the jobs it sees, marks open jobs
it did not see as closed, and marks the jobs that are new, reopened, or edited in what
the matcher reads (`jobs.match_due_at`); it does not match them itself. A failed fetch
changes nothing, and so does a board where no posting can be read (see Owner
decisions) or one listing over 10,000 postings. A failed scan logs a reason code
(`HTTP_404`, `TOO_LARGE`, `UNREADABLE`, `NO_VALID_JOBS`, `TOO_MANY_POSTINGS`, or the
error type, such as `TimeoutError`), never posting content.

**Matcher.** Pure functions in `core/matcher.ts`. A job must pass every hard filter
the user set:

| Preference | Hard filter | Counts as a hit |
| --- | --- | --- |
| `keywordsExclude` | none in title or description | never |
| `roles`, `keywordsInclude` | when any is set, a role in the title or a keyword in the title or description | `role`, `keyword` |
| `remotePolicies` | the job's policy is one of them, or unknown | `remote` |
| `locations` | a remote job, or the location contains one, or the location is unknown | `location` |
| `countries` | the job's accepted countries meet them, or none are stated | `country` |
| `minimumSalary` | the stated pay, in the same currency, reaches the minimum, or none is stated | `salary` |
| `seniority` | the level read from the title is one of them, or none can be read | `seniority` |

A match needs at least one hit, so a user with no preferences has no feed. Score:
the share of the set criteria that hit, where "what" (role or keyword) weighs 2 and
the rest 1, and an unknown counts half. A user keeps at most 500 matches, best first;
equal scores keep the newest job.

**When matching runs.** For one user against all open jobs when their preferences
changed: a cron every minute finds users whose `feed_state.matched_version` is not
their preferences' `updated_at` and queues a match keyed by both, so a save is matched
within about a minute and a lost job is found again. Until then the feed says
`matching`; a full match whose preferences were replaced meanwhile writes nothing, and
one leaves to job matching the jobs whose last change its read did not see: each job
keeps the id of the transaction that last made it new, edited or reopened
(`jobs.changed_xid`), checked against the full match's database snapshot, so a scan
that started earlier but committed later still counts as after. At start, before any
matching, the worker clears markers whose transaction id is ahead of the database's
own: a restore from a dump carries them over from the old server. Job matching
locks the users' preferences rows as the full match does, so a save cannot land
between its version check and its write.
For marked jobs against all users: a cron every minute matches them in batches,
writes each job's matches (a still-matching job keeps its `matched_at`, one that no
longer matches goes), and only then clears each mark it read. A run that fails, is
cut short or expires leaves the marks, so the next run matches the same jobs. A merged guest's
matches are dropped; the member's preferences changed, so the member is matched again.

**Feed.** Keyset paging on (score, job first seen, job id) with an opaque hex cursor; a
bad cursor or limit is a 400. Closed jobs are left out. The first page records the
time the feed was opened, and `newCount` counts matches since the time before.
`markSeen=false` (for the app's background sync) returns the same overview but records
nothing, so only the screen's fetch resets `newCount`.

## Security, plainly

- Default deny: both routes need a bearer token, and the feed reads only rows with the
  caller's user id. Jobs are public data, so `/jobs/{id}` is open to any signed-in user.
- Job sources are untrusted: fixed hosts (no SSRF from user input), timeouts, a size
  cap, contract validation before storage, and links checked by `WebUrlSchema` (http or
  https, no user info). The app still opens them as untrusted links.
- No new external dependency.

## Out of scope

Tracker writes (`trackerStatus` is read when the tracker table exists; null until
then), push for new matches, `POST /companies`, sources beyond those named here, stage 2 ranking.
