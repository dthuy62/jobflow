# 23. A merged guest's local data changes owner

Status: Accepted (2026-12-28)

Amends [ADR 20](0020-local-data-belongs-to-one-user.md), which cleared the local data at every change of owner.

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
  before: a sign-out, an expired session, another account, a guest the backend did not merge.
- **Moving is the store's choice, and clearing is the default.** A store that does not override `moveUserData`
  clears. `DatabaseUserData` moves: in one transaction, every table with an `ownerUserId` column has the guest's rows
  re-keyed to the account, as the backend did with the guest's data. The tracker sync is cancelled first, as in a
  clear, and the run that the new session starts sends the marks.
- **It survives a crash.** The session and `mergedFrom` are one write, and the owner is recorded only after every
  store moved. A crash in between, or a store that fails, leaves the old owner, so the next launch moves again.
  Moving twice changes nothing.

Not done: keeping only what the server lacks and clearing the copies of the server's. Moving every row is one
generic statement per table and needs no list of which tables are copies; the screens and the sync refresh the
copies as after any launch.

## Consequences

A guest who signs in keeps an unsaved CV draft and tracker marks not sent yet. A new table that names its owner in
`ownerUserId` is moved with no code; one that names it otherwise is left under the guest's id until the next clear.
`mergedFrom` stays in the stored session for its life: it has an effect only while the local data is still that
guest's, and a guest's id is never given to another user. Local data is still lost when it becomes someone else's;
that stays accepted for tracker marks (`TrackerSyncWorker`'s `shortcut:`) and for a CV draft at sign-out.
