# Screens and UI state

- A stateful `XScreen(viewModel: XViewModel = hiltViewModel(), ...)` collects state and calls a stateless
  `XContent(state, onAction...)`. `XContent` has a `@Preview` and no Hilt.
- `UiState` is an immutable data class, or a sealed interface when states exclude each other
  (`Loading` / `Content` / `Error`). Never parallel booleans such as `isLoading` + `hasError`.
- Lists in state are `ImmutableList` (`persistentListOf()`, `toImmutableList()`).
- Collect with `collectAsStateWithLifecycle()`.
- Events are state (ADR 18): a tap that only navigates calls the navigation callback in `XContent`; something the
  ViewModel must show once (a snackbar) is a state field the screen clears with a "shown" intent after showing it.
- ViewModels expose `DataSourceError` or the feature's own error; the screen maps it to a string resource. ViewModels never hold `Throwable` or SDK
  types.
- Screens take navigation callbacks (`onOpenSettings`, `onBack`); `navigation/NavGraph.kt` wires them.
