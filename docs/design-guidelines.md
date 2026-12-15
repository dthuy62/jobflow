# Design Guidelines

The full design, with flows, states and exact values, is in
[the JobFlow UX design](superpowers/specs/2026-10-30-jobflow-ux-design.md).

## Product Feel

JobFlow should feel like an AI product: vivid colour, big confident type, real
glass, and motion that means something. It asks for almost nothing: one sentence
instead of a form, no waiting and no long flows. Avoid generic dashboards.

## Android Visual Language

The visual system is **Vivid**. Material 3 supplies the rules, and colour and glass
make it distinctive. Neo-brutalist is retired; do not use it for new screens.

Where it lives in `android/app`:

- Tokens in `ui/theme`: `Color.kt`, `Type.kt`, `Spacing.kt`, `Tokens.kt` and `Theme.kt`.
  `JobFlowTheme` wraps `MaterialExpressiveTheme`; what Material has no slot for (the
  gradient, chip and status tones, orb colors) is read through `JobFlowTheme.tokens`.
- Components in `ui/components`, one file per group from the canvas
  (`JobFlowButtons.kt`, `JobFlowChips.kt`, `JobFlowRows.kt`, `JobFlowSurfaces.kt`…),
  each named with the `JobFlow` prefix.
- A debug-only catalog in `src/debug` (`CatalogActivity`, its own launcher icon in
  debug builds) shows them in the order of the canvas's "Design system" page.

Rules:

- Background: a fixed near-white ground with soft peach, rose, lilac and sky blooms,
  light rather than hot. Long reading sits on white. Strong colour is kept for the
  black hero card, the orb, the score pill and the AI ring.
- Text on the gradient is ink, or sits on a translucent white panel with a soft
  violet shadow.
- Font: Google Sans Flex, weights 400 to 700, on the Material 3 type scale.
- Spacing: 4, 8, 12, 16, 20, 24, 32 only. Screen margin 16, between cards 12,
  inside a card padding 16.
- Size: compact Vivid, from the canvas's scale note. Buttons 40 (Small) in cards
  and rows, 48 (Medium) only for a screen's main call to action; icon buttons 40;
  composer 44; chips 32; feed rows 56, logo tiles 40; touch targets 48.
- Shape: Material 3's scale. Controls full, sheets 28, cards and hero 20
  (`largeIncreased`), rows 16, chips 8; inner radius = outer radius − padding.
- Type: no display styles; titles are `headlineMedium` (28): the medium top app
  bar, the Welcome slide, the Get Started question and sheet titles. The Get
  Started sentence is `titleLarge`, card titles `titleMedium`, buttons `labelLarge`.
- Scroll: iOS-style tab titles (`JobFlowPage`). The large title is the first line
  of the content and scrolls with it one-to-one; as it reaches the pinned bar it
  blurs out and a small centred title fades in. The bar has no solid container:
  its edge fades the content under it. All of it is read in the draw phase.
- Details and sources: the `material-3` skill in `android/.claude/skills/`.
- Icons: Material Symbols Rounded, outlined, filled when selected. Tabs are icons
  only, each with a content description.
- Primary action: a black pill.
- The orb means AI is at work or about to be. It is never decoration.
- Real glass (`kyant/backdrop`) is only for the navigation bar and the Get Started
  composer. Cards use plain translucency so scrolling stays smooth.
- A screen scrolls as one page; no half-screen scroll panels under a fixed header.

## Compose Structure

- Keep screen-level state in ViewModels.
- Keep UI functions stateless where practical.
- Split reusable pieces into focused components only when they are reused or
  materially reduce complexity.
- Use previews for non-trivial components when useful.
- Avoid putting network DTOs, Room entities or exceptions in UI state.

## UX States

Every screen backed by the API should consider:

- Loading, with skeletons rather than a blocking spinner.
- Ready.
- Empty, which looks intentional and says what to do next.
- Validation error.
- Guest, signed out, or sign-in required.
- Service unavailable, which keeps the user signed in.
- Last-known local data when available.

A job with no AI score is normal and must look finished.

## Accessibility

- Keep text contrast high.
- Do not rely on color alone for state.
- Use touch targets large enough for mobile.
- Preserve readable font sizes, and let big headlines wrap.
- Provide meaningful labels for icon-only actions.
- Respect the system's reduced motion setting.

## Copy

- Prefer short action-oriented labels.
- Surface setup failures in user language, not backend jargon.
- All user-facing wording lives in Android string resources, because the app is
  multi-language and the server is English-only.
- Do not show local absolute paths, tokens, CV text, or provider keys in UI
  errors.
- Do not use "career-ops" in anything user-facing.
