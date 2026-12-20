# 21. Show the tab bar on tabs and their pages, hide it under full-screen tasks

Status: Accepted (2026-12-16)

## Context

The app has one Navigation 3 back stack under a `Scaffold` whose bottom bar showed on every entry. Opening the
preferences editor, a full-screen task with a close button, kept the bar on screen and could switch tabs mid-edit.

Google's own code shows two kinds of destination. In the Navigation 3 recipes "Common navigation UI" and "Multiple back
stacks", and in Now in Android, a page inside a tab (chat detail, topic detail) keeps the bar. A modal task covers it:
Now in Android opens Settings as a dialog over the whole app. Navigation 3 1.3 (alpha in December 2026) moves the bar
into each scene with `SceneDecoratorStrategy`, so each scene decides whether it has one.

## Decision

- **Tab** (`TopLevelTab` routes) and **pages opened inside a tab** (job detail, later): the bar stays.
- **Full-screen task** (edit what you want, upload a CV, anything with a close button and its own save): the bar slides
  away while it is on top and comes back when it closes. The selected tab stays the one it was opened from.
- `TopLevelTab.isTabOnTop(backStack)` decides this in `NavGraph.kt`; screens never know about the bar.

Rejected:

- `DialogSceneStrategy` for full-screen tasks: a dialog is its own window, which brings back the keyboard and
  edge-to-edge problems the composer screens just had fixed.
- A second `NavDisplay` above the tabs, like Flutter's root navigator: more structure for the same result.
- Navigation 3 1.3 alpha now: it moves Compose animation to 1.14 alpha across the whole app.

## Consequences

A new full-screen task needs no navigation code beyond its entry: it is not a tab, so the bar hides. A new page that
should keep the bar must be decided per screen; today the rule is "not a tab route means no bar", so a job detail page
will need `isTabOnTop` widened to the pages that keep it.

When Navigation 3 1.3 is stable, move the bar into a `SceneDecoratorStrategy` and mark full-screen entries with entry
metadata; the rule above stays the same.
