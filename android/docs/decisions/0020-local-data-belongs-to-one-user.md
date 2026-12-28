# 20. Local data belongs to one user

Status: Accepted (2026-12-15). Amended by [ADR 23](0023-a-merged-guests-local-data-changes-owner.md): a guest the
backend merged into the account keeps their local data, which changes owner.

Replaces `SessionObserver` from [ADR 13](0013-keep-auth-self-contained-with-one-session-source.md) with
`UserDataStore`. Taken from ADR 11 of android-agentic-starter, without its session encryption (rejected in
[ADR 15](0015-sign-in-through-the-backend-and-keep-only-its-session.md)).

## Context

Each cache cleaned itself through a `SessionObserver` (`FeedSessionCleanup` deleted other users' feeds), so every new
table was one more clean-up to remember. The service told observers about a change of user it tracked in memory, and a
failed clean-up waited for the next launch to be noticed. A guest who signed in with Google stayed on the same root
screen, so the guest's screens and ViewModels lived on into the member's session. A session the backend ended dropped
the user on Welcome with no reason, and a sign-out that could not remove the session did nothing visible.

## Decision

- **Local data has an owner.** The session file keeps the id of the user the local data belongs to, apart from the
  session. Before a session is published, the service compares it with the owner: someone else's data is cleared, then
  the new owner is written. A clean-up that fails keeps the old owner, so the next change or launch clears again. The
  owner's own data is kept from one launch to the next.
- **Stores register themselves.** Anything holding user data implements `UserDataStore` and is bound with
  `@Binds @IntoSet`; a Konsist test fails for one that is not. The database is one store (`clearAllTables()`), so a
  table added later needs no code. Every store runs even if one fails.
- **Screens follow the user.** The root `Crossfade` targets the root and the user id, so a new user, a guest upgraded
  to a member included, gets new screens and the old ViewModels are cleared with them.
- **The user hears why.** A session the backend ended is `SignedOut(expired = true)`; Welcome opens on its sheet and
  says so. `signOut()` returns `Either`: if the session cannot be removed it fails with `SignOutFailed` and the member
  stays signed in, because the next launch would sign them back in.

Not yet: a user scope that cancels background work for the user before clearing, and an `Ending` state that shows
nothing of the user while it clears. There is no background work for the user yet; add both with the first feed sync,
or a sync could write the previous user's data after the clean-up.

## Consequences

A new table needs nothing and a new store one binding. A guest who signs in with Google loses their local cache, which
the backend has moved to the account and the app fetches again. Existing installs have no owner yet, so their cache is
cleared once after the update.
