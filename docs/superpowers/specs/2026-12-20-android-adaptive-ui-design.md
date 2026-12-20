# Android adaptive UI: every window from a small phone to a tablet

Status: approved by the owner, 2026-12-20 (glass look kept; two panes from 600 dp). Android only; no API or backend change.

## Intent

The owner sees the app as too large: on a 360×640 dp phone, the Jobs tab spends about two thirds of the screen on its
header, the alerts card and the first ("hero") job, before the list starts. The owner wants the app to look and work
right on every Android window: small and normal phones, foldables (closed, open, half open) and tablets, in portrait,
landscape and split screen. UI and UX come first.

Two outside facts make this required, not optional:

- The app targets API 37. On any display whose smaller side is at least 600 dp, Android already ignores orientation and
  resizability limits, so the app is stretched across foldables and tablets today, whatever it declares.
- Google Play (announced 2026-11-18): from **April 2027**, new apps and updates must meet **Tier 3 "Adaptive ready"** of
  the adaptive app quality guidelines for foldables, and list 3 foldable screenshots. Tier 2 earns the "Optimized for
  large screens" badge.

Vietnam context: 360×800 dp is the most common Android window (StatCounter, November 2026, about 10%); 360×640 is the
stress case.

## Goals

1. **Small and short windows look compact without losing readability.** On 360×640 dp the Jobs tab shows at least
   four job rows above the fold with no alerts card (today about two).
2. **Wide windows use their width.** From medium width (600 dp), navigation moves to a side rail and the Jobs tab
   shows the list and a job's detail side by side, so an open foldable (about 800 dp) gets two panes of about 400 dp.
3. **Nothing breaks when the window changes.** Rotation, fold and unfold, split-screen resize and font scale changes
   keep the tab, the scroll position, the selected job and any typed text.
4. **Tier 3 by April 2027, Tier 2 soon after.**
5. **Regressions are caught before merge**, by screenshots at fixed sizes and by state tests, not by eye.

## Non-goals

- A user setting for density (Gmail's Default/Comfortable/Compact). Later, if the defaults are not enough.
- Keyboard, mouse and stylus beyond what Tier 3 asks (basic focus and Enter/Esc). Tier 2's full keyboard and
  right-click support comes with the badge work.
- ChromeOS, Android XR and desktop windows beyond what the size classes already cover.
- New features in the job detail beyond what the API returns today (no apply flow, no tracker editing).

## Anti-goals (a failure even if it works)

- **Smaller text or touch targets to fit more.** Body text stays at its current sp; every target stays at least
  48×48 dp; the user's font scale (up to 200%) is never capped.
- **A phone that looks worse.** On a normal phone (Pixel 8, 412×915 dp) the app changes only in the header and hero
  card, and only toward more content.
- **Layout by device type.** No "is tablet" or "is foldable" checks; only window size classes and window posture.
- **Stretched controls.** No full-width buttons, fields or sheets on medium and wider windows.

## Constraints

- Layers and rules in `android/AGENTS.md` and `android/.claude/rules/compose-ui.md` stand (the rules already ask for
  window size classes and `NavigationSuiteScaffold`-style navigation).
- Material 3 Expressive look stays, including the floating glass tab bar on phones (ADR 21 hides it under full-screen
  tasks; that stays).
- Versions only in `gradle/libs.versions.toml`. Adaptive APIs marked experimental are allowed, opted in at the call
  site, with versions pinned.
- Job detail reads `GET /api/v1/jobs/{jobId}` (already served by the backend, `JobDto` with `descriptionText`); the app
  does not call it yet.

## Approaches considered

### Navigation on wide windows

| | How | Trade-off |
| --- | --- | --- |
| **A (chosen)** | Keep the floating bar on compact width; from medium width the same glass pill turned upright as a rail on the start edge (owner, 2026-12-20; the pill instead of `WideNavigationRail` confirmed by the owner after step 3). The switch is our own branch on the window width. | Keeps the app's look everywhere and one component for bar and rail; icons only, no expanded rail with labels. |
| B | Adopt `NavigationSuiteScaffold` everywhere. | Least code, but its slot for a custom component was removed in material3-adaptive 1.4.0-alpha01, so the floating glass bar goes. |
| C | Floating bar on every width (today). | Fails Tier 2; the bar sits far from the hand on a tablet in landscape. |

### Density on small and short windows

| | How | Trade-off |
| --- | --- | --- |
| **A (chosen)** | Change layout, not type: the page title becomes a collapsing app bar; on compact height it starts collapsed; the subtitle folds into the bar; the hero card gets a height cap and becomes a normal row on compact height; card padding 16 → 12 dp. | Fixes the measured cause; text stays readable. |
| B | Shrink the type scale and spacing everywhere. | Hurts readability and accessibility; Google treats dense UI as opt-in for that reason. |
| C | A density setting. | Real value later; puts the burden on the user now. |

### Job detail on wide windows

| | How | Trade-off |
| --- | --- | --- |
| **A (chosen)** | A real in-app job detail screen (`JobDetailRoute`), placed by Navigation 3's `ListDetailSceneStrategy`: one pane on compact width (push), list and detail side by side from medium width (600 dp, owner), with a placeholder when nothing is selected. "Open the posting" opens the source page in a Custom Tab. | Needed anyway (rows go nowhere today); the strategy keeps back, predictive back and state across fold. |
| B | Two-pane layout written by hand with `BoxWithConstraints`. | Re-implements back handling and pane sizing that the strategy already does. |
| C | Keep opening the posting outside the app. | Nothing to put in a second pane; Tier 2 asks for list-detail. |

## Design

### Window information

- One source: `currentWindowAdaptiveInfoV2()` (material3-adaptive 1.3.0). Branch with
  `windowSizeClass.isWidthAtLeastBreakpoint(...)` and `isHeightAtLeastBreakpoint(...)`.
- Breakpoints: width compact < 600, medium 600–840, expanded 840–1200, large ≥ 1200 dp; height compact < 480,
  medium 480–900, expanded ≥ 900 dp.
- Read once near the root (`MainTabs`) and passed down as plain values (for example a `PageDensity` of `Regular` or
  `Compact`, and a `TabNavigation` of `Bar` or `Rail`), so screens and previews stay free of window APIs.
- Height (step 2, builder's call): `PageHeight` (`Tall`, `Short` under 700 dp, `VeryShort` under 480 dp) comes from
  the window's own height (`LocalWindowInfo.containerSize`) in `TabShell`, because the 700 dp line is not a size-class
  breakpoint. Screens read it through `LocalPageHeight`, which defaults to `Tall`, so previews need nothing.

### Navigation

- Compact width (any height): the floating bar, as today.
- Medium width and wider: the glass pill as a rail on the start side with the same four tabs, on the same glass backdrop
  as the floating bar (content blurred through it, `layerBackdrop`); content pads by the rail's width at the start
  instead of the bar's height at the bottom; the floating bar is not shown. Tabletop posture keeps the bar (bottom half is the hand's).
- The tab back stack logic (`topLevelStack`, `TopLevelTab`) does not change; only the component that shows it does.
- Built in step 3, confirmed by the owner: the rail is the floating bar's own glass pill turned upright
  (`JobFlowNavigationRail`, sharing `GlassTabs` with `JobFlowBottomNavigation`), not `WideNavigationRail`, so bar and
  rail are one component with the same droplet indicator. `TabShell` picks it from the window's own width, as step 2
  does for height, so material3-adaptive is still not needed.

### Page header and density

- The glass look wins (owner, 2026-12-20): `JobFlowScaffold` keeps its own header, the large title scrolling into the
  pinned glass bar. It is not replaced by `LargeFlexibleTopAppBar`.
- Compact height (landscape phone) or a window under 700 dp tall: the scaffold leaves out the large title, so the page
  starts with the pinned glass bar already showing the title, and the subtitle line ("12 new jobs…") sits in that bar
  as supporting text. This is a change to the shared scaffold, used by every tab and its lazy variant.
- Jobs tab order: title, summary line, then the alerts offer as a dismissible row below the summary, not a card between
  title and summary. Step 2 moved the summary into the header, so the offer already sits below it; turning the card into a
  row is left for a later step.
- Hero card: max height about 96 dp of content, title in `titleMedium`, one line of reason; on compact height it
  renders as a normal row.
- Rows keep `heightIn(min = 64.dp)`, never a fixed height, so large fonts grow them instead of clipping.
- Wide windows keep `adaptiveContentWidth()` for single-column screens (Settings, Inputs, the preference editor);
  margins 24 dp from medium width.

### Job detail (list-detail)

- New `JobDetailRoute(jobId)` with a ViewModel (MVVM-lite). It shows at once what the cached feed already holds for
  that job (title, company, location, salary, match score and reasons, from Room), then fills in the description from
  `GET /jobs/{jobId}`. `JobDto` has no match reasons, so a job that is not in the cached feed shows no reasons; no API
  change. One action: "Open the posting". (Builder's call, 2026-12-20.)
- `NavDisplay` gets `sceneStrategies = listOf(rememberListDetailSceneStrategy(directive))`, with a directive that allows
  two panes from medium width (600 dp) instead of the default expanded (840 dp), and no gap between panes; `FeedRoute` is tagged
  `listPane(detailPlaceholder = …)`, `JobDetailRoute` `detailPane()`. Opening a job is `backStack.add(JobDetailRoute)`.
- The detail shows its own back button only when it is alone (`LocalListDetailSceneScope.current == null`).
- The selected job lives in the back stack, so rotation and fold keep it. It does not survive a tab switch or a tap on
  the new-jobs notification: both reset the stack to the tab, as today. (Builder's call.)
- When two panes show and no job is chosen yet, the first job in the feed opens in the detail pane, so half the screen
  is never empty; the placeholder shows only while the feed is loading or empty. (Builder's call.)
- Tab navigation and the detail: the rail stays beside a job detail; like the bar it hides under full-screen tasks such
  as the preference editor (ADR 21, step 3). On a phone, the floating bar hides while the detail covers the
  list, like the preference editor today (ADR 21); `TopLevelTab.isTabOnTop` learns that a detail beside the list does
  not cover the tab. (Builder's call.)

- Built in step 4:
  - The detail shows no match score: the cached feed holds reasons only, and the AI score has no API yet.
  - "Two panes" means side by side (`maxHorizontalPartitions > 1`). The library's directive also allows two rows on
    any phone 900 dp tall or more, which the list and detail never use; the tabletop layout is step 5.
  - Beside the list, choosing another job replaces the one shown, so back leaves the detail in one step.
  - material3-adaptive 1.3.0 (`adaptive-navigation3`) and `androidx.browser` 1.10.0 join the version catalog.
  - On a short window the pinned bar shows the job's title on one line, so a long title is cut there.

### Foldables

- Tabletop (half open, horizontal fold): navigation stays a bottom bar; list-detail stacks the list under the fold and
  the detail above. Book posture: the scaffold's panes already avoid the hinge.
- Read from `windowPosture`; no device checks.

### State across window changes (Tier 3)

- Every screen keeps scroll position (`rememberLazyListState` in saved state), typed text (`rememberSaveable` or the
  ViewModel), the selected tab and the selected job across rotation, fold/unfold and resize.
- The app keeps working while another app has focus in split screen (no pausing work on `onPause`).

## Testing

All on the JVM unless noted; CI already runs `verifyRoborazziDevDebug`.

- **Screenshot sizes** for each top-level screen and the job detail: 360×640 at font 1.0 and 2.0, 412×915 (Pixel 8),
  800×360 (phone landscape, compact height), 802×802 (foldable open, 1:1), 1024×768 (foldable 4:3 / small tablet landscape), 1280×800 (tablet landscape).
  Qualifier strings, not device constants. Each PR shows the before and after images for these sizes.
- **Posture:** `WindowLayoutInfoPublisherRule` with a half-opened `FoldingFeature` for tabletop and book.
- **State:** `StateRestorationTester` for scroll position, selected job and typed text.
- **Navigation:** Compose UI tests that opening a job pushes the detail on compact width and fills the second pane on
  medium width, and that back returns to the list in both.
- **Emulator (manual, before each release):** Pixel Fold and Pixel Tablet emulators, the Tier 3 checklist.

## Delivery

Each step is one PR with before/after screenshots; no step merges if any size looks worse.

1. **Foundation:** material3 1.5.0 stable (from 1.5.0-rc01); the tab frame pulled out of `MainTabs` as a stateless
   `TabShell`, so screenshots show every tab with its bar; the screenshot sizes and state tests above, recording today's
   UI. No visible change. material3-adaptive, adaptive-navigation3 and the window information plumbing come with the
   first step that reads them (2 and 4), not before.
2. **Density:** collapsing header, compact-height behaviour, Jobs tab order, hero card.
3. **Navigation:** rail from medium width.
4. **Job detail and list-detail:** the new screen, repository call and scene strategy; Custom Tab for the posting.
5. **Postures and Play:** tabletop layout, the Tier 3 checklist on emulators, foldable screenshots for the listing.

Steps 1–3 fix what the owner sees and cover most of Tier 3; steps 4–5 must land before April 2027.

## Left to the builder

- Exact dp values within the limits above, judged on the screenshots.
- Rail collapsed or expanded at large widths.
- Names of the window value types.

## Risks

- **Experimental APIs** (`ListDetailSceneStrategy`, flexible app bars) change between releases: pin versions, upgrade
  on purpose.
- **Back stack with panes:** a job opened on a tablet then folded to a phone must show the detail, and back must return
  to the list; covered by the navigation tests.
- **Two layouts to keep working:** every new screen gets the screenshot sizes from step 1.
- **Sources:** Google's own docs and posts (2025–2026); Play's spending figures for large screens are not used as an
  argument.
