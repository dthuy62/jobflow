---
name: material-3
description: Use when sizing, spacing, shaping or animating Compose UI, or fixing scroll, insets and app bar behaviour, so screens follow Material 3 Expressive.
---

# Material 3 Expressive in Compose

The reference for sizes, spacing, shapes, type, scroll and motion in this app. Sources: m3.material.io and the
`androidx.compose.material3` docs on developer.android.com, which win over this file. Token tables were checked against
hamen/material-3-skill (MIT, Ivan Morgillo); its web-only parts and wrong Expressive button heights are left out.

Use the app's own pieces first: `ui/theme/Spacing`, `MaterialTheme.shapes`, `MaterialTheme.typography`,
`MaterialTheme.motionScheme` and the `JobFlow*` components. Never hard-code a dp value in feature code.

## Spacing

- A 4 dp grid. Screen margin 16 on compact windows, 24 on medium and wider.
- Between cards or grouped blocks 12; inside a card padding 12 and 12 between its rows (the adaptive UI design).
- Between chips 8. Between a label and its value 4.
- Wide windows constrain content (`Modifier.adaptiveContentWidth()`), they do not stretch it.

## Sizes

| Element | Height | Padding and notes |
| --- | --- | --- |
| Button XS / S / M / L / XL (Expressive) | 32 / 40 / 56 / 96 / 136 | S: 16 horizontal, M: 24. In-card and inline actions are S; a screen's main call to action is M. |
| Icon button | 40 container, 24 icon | 48 touch target |
| FAB / small / large | 56 / 40 / 96 | |
| Chip | 32 | 16 horizontal (8 on the icon side), shape `small` (8), `labelLarge`. Touch target 48. |
| List item one / two / three lines | 56 / 72 / 88 | 16 horizontal; 24 icon or 40 avatar leading |
| Text field | 56 | |
| Top app bar small / medium / large | 64 / 112 / 152 | Title `titleLarge` collapsed, `headlineSmall` medium, `headlineMedium` large |
| Navigation bar | 64 (flexible) / 80 (baseline) | Floating toolbar 64 |
| Bottom sheet | top corners 28 | drag handle 32 × 4 |
| Touch target | at least 48 × 48 | `minimumInteractiveComponentSize()`; the visual can be smaller |

## Shapes

`extraSmall` 4, `small` 8, `medium` 12, `large` 16, `extraLarge` 28, plus `full`. Cards use `medium`, chips `small`,
sheets and dialogs `extraLarge`, buttons and the composer `full`. A nested shape's radius is the outer radius minus the
padding between them.

## Type

| Role | Size / line | Use |
| --- | --- | --- |
| display L / M / S | 57/64, 45/52, 36/44 | One hero line, never in a list or card |
| headline L / M / S | 32/40, 28/36, 24/32 | Screen titles, large app bar |
| title L / M / S | 22/28, 16/24, 14/20 | App bar, card titles, list headlines |
| body L / M / S | 16/24, 14/20, 12/16 | Text |
| label L / M / S | 14/20, 12/16, 11/16 | Buttons, chips, tags |

A card title is `titleMedium`, its key line at most `titleLarge`.

## Scroll, insets and app bars

The app is edge to edge. One scroll container per screen, and it reaches the screen edges:

```kotlin
val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    topBar = { LargeTopAppBar(title = { Text(title) }, scrollBehavior = scrollBehavior) },
) { padding ->
    LazyColumn(contentPadding = padding) { /* items */ }
}
```

- Content scrolls *under* the bars, never under the status bar without one: pass the scaffold's padding as
  `contentPadding` (or padding inside the scroll), so the first item starts below the bar and the last one clears the
  bottom bar.
- `exitUntilCollapsed` for a large title that shrinks to a pinned small bar; `enterAlways` for a bar that hides on
  scroll down and returns on scroll up; `pinned` when it never moves.
- `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)` on the scaffold, or the bar never reacts.
- Text input: `Modifier.imePadding()` on the bottom bar or composer, so the keyboard never covers it.
- Long or unbounded content is a `LazyColumn` with stable `key`s; never nest two scroll containers on one axis.
- Predictive back works through `BackHandler`/`PredictiveBackHandler` and the platform sheet, not custom gestures.

## Motion

`MaterialTheme.motionScheme` springs only: `fastSpatialSpec` for small moves such as a press, `defaultSpatialSpec` for
layout and position, `defaultEffectsSpec` for fades and colour. Never a tween with a hand-picked duration.
