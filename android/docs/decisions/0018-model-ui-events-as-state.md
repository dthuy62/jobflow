# 18. Model UI events as state, not as an effect channel

Status: Accepted (2026-12-14)

Replaces the "Effect" part of [ADR 2](0002-default-to-mvvm-lite-and-use-mvi-when-needed.md).

## Context

`MviViewModel` had a `Channel` of one-shot effects, collected with `CollectEffects`. The Android guide on
[UI events](https://developer.android.com/topic/architecture/ui-layer/events) advises against this: an event sent while
no collector is active can be lost or arrive late, and the event is invisible in the state a test or a screenshot sees.
In `ui/home` both effects were avoidable: "open inputs" and "open health details" start with a tap in the UI.
android-agentic-starter made the same change on 2026-12-14.

## Decision

The ViewModel exposes state only. Pick the first rule that fits:

- **Event starts in the UI and needs no business logic** (navigation from a tap, opening a sheet): the UI handles it
  directly, calling the navigation callback. If the tap also changes state, the UI sends that intent first, then
  navigates (Home's dialog: `DismissDialog`, then `onOpenSettings()`).
- **UI behaviour that follows a state change** (scroll to a new item, focus a field): the screen reacts to the state
  with `LaunchedEffect(key)`.
- **ViewModel raises something the user must see once** (a snackbar after a save, navigate after a sign-in succeeds):
  put it in state, for example `val userMessage: UiError?`, and add an intent such as `MessageShown` that the screen
  sends after handling it, which clears it.

`MviViewModel` keeps `State` and `Intent` only; `UiEffect` and `CollectEffects` are removed.
Rejected: keeping the `Channel` (can drop events, as above); `SharedFlow(replay = 0)` (drops events with no collector).

## Consequences

Every event is visible in `state.value`, so tests, previews and screenshots cover it. Navigation that starts in the UI
is tested against `XContent` (`HomeContentTest`), not the ViewModel. A ViewModel-raised event costs one field and one
"shown" intent.
