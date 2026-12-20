# 22. Number the errors a message cannot explain, and show sign-in errors in a snackbar

Status: Accepted (2026-12-16)

Extends [ADR 19](0019-classify-data-source-errors-by-meaning.md): errors stay classified by meaning; some now also
carry a number.

## Context

Signing in with Google while offline showed nothing. Google reports that failure as a cancelled sheet
(`GetCredentialCancellationException`, "[16] Account reauth failed"), and the app read every cancel as "the user closed
it". Even a failure the app did map showed only as a small line inside the sign-in sheet.

The failure also showed a second gap. "Sign-in did not finish" covers a Google failure, a Firebase failure, a server
that is down and a session that could not be saved. The user cannot tell support which one it was, and no message can
name them all without turning technical.

## Decision

- **A failure whose message cannot say where it failed carries an `ErrorCode`.** The UI shows it after the message:
  "Sign-in did not finish. Try again. (20002)". A failure whose message already tells the user what to do ("add a
  Google account", "free up space") has none.
- **Five digits, the first one is the area:** 1 connection, 2 Google and Firebase, 4 the API refused, 5 the API failed,
  6 storage on the device, 9 a bug in the app. `ErrorCode` in `core/common` is the only list. A number shown to users
  is never renumbered or reused.
- **The code is set where the failure is recognised.** `DataSourceError.errorCode` numbers data source failures.
  `AuthError.SignInFailed(code)` carries the number of the step that failed: Credential Manager, Firebase, the API or
  the session store. `UiError.code` takes it to the screen and `UiError.text()` renders it.
- **Closing Google's sheet is never an error**, online or offline: it is the user changing their mind. Google reports
  the user closing it ("[16] Cancelled by user.") and a sign-in that failed after an account was picked ("[16] Account
  reauth failed.") as the same `GetCredentialCancellationException`; only the message tells them apart. Only the known
  failure text ("reauth failed") is a failed sign-in (20002); any other message, or none, is the user. An unknown
  wording therefore reads as a close: a missed error is better than blaming the user for closing a sheet.
- **Offline, the sheet does not open**: the app says so at once (`AuthError.Network`, 10001) instead of letting Google
  fail behind an account picker. `AuthViewModel` asks `NetworkMonitor` (`core/network`), the one injected check for a
  connection, which tests fake.
- **The screen reports a shown error back** (`AuthIntent.ErrorShown`), which clears it, so the same failure twice shows
  twice.
- **Welcome shows a sign-in error in a snackbar** above the buttons, once per failure (ADR 18: the error is state, the
  snackbar follows it). A new attempt clears the error and hides the snackbar. Why a session ended shows the same way, once:
  after the screen has shown it or the user tries again, it does not come back.

## Consequences

- Support can map a number to the step that failed without logs.
- A new failure that needs a number adds one `ErrorCode` entry; `ErrorCodeTest` checks numbers stay unique and five
  digits long.
- Settings and the preferences forms keep their inline errors, now with the number.
- The close-or-fail test reads Google's message text, which Google can change. `GoogleSignInErrorsTest` pins the two
  texts seen on a device; if a failure ever shows nothing, its new wording belongs there.
