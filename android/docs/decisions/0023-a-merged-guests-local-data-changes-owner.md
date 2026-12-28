# 23. A merged guest's local data changes owner

Status: Accepted (2026-12-28)

Amends [ADR 20](0020-local-data-belongs-to-one-user.md), which cleared the local data at every change of owner, and
[ADR 15](0015-sign-in-through-the-backend-and-keep-only-its-session.md), which kept nothing of a guest once their
session was gone.

## Context

ADR 20 was written when everything on the device was a copy of the server's: clearing lost nothing, because the app
fetched it again. A guest who signs in with Google gets the account's user id, so the rule treated them as someone
else and cleared their data too. That stopped being harmless when Room began to hold data the server does not have:
a tracker mark not sent yet (2026-12-21, seconds) and then a CV draft (2026-12-28, minutes to days). A guest who
edited their CV and signed in before saving lost the edit, with no warning.

The backend already says when it moved a guest's data to the account: `guestMerged` in the sign-in answer. The app
only logged it.

## Decision

- **A merged guest is not someone else.** When the backend answers `guestMerged`, the member's session is stored with
  `mergedFrom`, the guest's user id, in the same write. Before a session is published, an owner that equals
  `mergedFrom` has their data moved to the new owner (`UserDataStore.moveUserData`). Any other owner is cleared, as
  before: a sign-out, a member's expired session, a guest ended with no sign-in sent, another account, a guest the
  backend did not merge.
- **A guest ended after a sign-in named them waits for the next sign-in** (owner, 2026-12-28). A sign-in can merge
  the guest and lose its answer: the device is still the guest, the backend has ended that session, and the guest's
  next request ends it here too. So a sign-in first records that it is about to name the guest
  (`SessionStore.markGuestNamed`). When such a guest's session is cleared, the store keeps who they were
  (`SessionStore.endedGuest`: user id and refresh token) and their data is not cleared. The next Google sign-in
  sends that token as it would a live guest's. The backend answers `guestMerged` for a guest it merged into that
  same account, so the data moves; for any other account, or a guest it ended for another reason, the data is
  cleared. Saving a session forgets the ended guest. A guest no sign-in named cannot have been merged, so nothing
  is kept of them. Unlike the `PendingLogin` that ADR 15 removed, there is no target and no rollback: the backend
  decides.
- **Moving is the store's choice, and clearing is the default.** A store that does not override `moveUserData`
  clears. `DatabaseUserData` moves: in one transaction, every table with an `ownerUserId` column has the guest's rows
  re-keyed to the account. The tracker sync is cancelled first, as in a clear, and the run that the new session
  starts sends the marks.
- **It survives a crash.** The session and `mergedFrom` are one write, and the owner is recorded only after every
  store moved. A crash in between, or a store that fails, leaves the old owner, so the next launch moves again.
  Moving again after a move that worked changes nothing. After one that failed, the member may have written rows
  since: a row the account already has wins, and the guest's row for it is dropped.

Not done: keeping only what the server lacks and clearing the copies of the server's. Moving every row is two
generic statements per table and needs no list of which tables are copies; the screens and the sync refresh the
copies as after any launch. Until they do, a copy can differ from the account's: the backend drops the guest's feed
at a merge, and the device still shows it.

## Consequences

A guest who signs in keeps an unsaved CV draft and tracker marks not sent yet. A new table that names its owner in
`ownerUserId` is moved with no code; one that names it otherwise is left under the guest's id until the next clear.
`mergedFrom` stays in the stored session for its life: it has an effect only while the local data is still that
guest's, and a guest's id is never given to another user. Local data is still lost when it becomes someone else's;
that stays accepted for tracker marks (`TrackerSyncWorker`'s `shortcut:`) and for a CV draft at sign-out.

A guest who tried to sign in, failed, and was later ended by the backend for another reason (90 days unused, say)
keeps their local data and their ended refresh token on the device, in app-private storage left out of backup,
until someone signs in there or the app is uninstalled. No screen shows that data: the app is signed out. Whoever
signs in next gets it only if the backend says it merged that guest into their account. A guest who never tried to
sign in is cleared when the backend ends them, as before.

After a move that failed and a sync that then ran, a guest's unsent mark for a job the server already had a mark
for is dropped (`DatabaseUserData`'s `shortcut:`).
