package me.dthuy.jobflow.ui.getstarted

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.model.Preferences
import me.dthuy.jobflow.testing.FakeFeedRepository
import me.dthuy.jobflow.testing.FakePreferencesRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditPreferencesViewModelTest {
    private val feed =
        FakeFeedRepository(FeedPage(emptyList(), nextCursor = null, isMatching = true, overview = null).right())

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the editor opens with the sentence written last time`() {
        val preferences =
            FakePreferencesRepository(Preferences(roles = listOf("Nurse"), aim = "Nurse in Hanoi").right())

        val viewModel = EditPreferencesViewModel(preferences, feed)

        assertEquals(EditPreferencesStatus.Ready("Nurse in Hanoi"), viewModel.state.value.status)
    }

    @Test
    fun `a failed load can be retried`() {
        val preferences = FakePreferencesRepository(DataSourceError.NetworkUnavailable.left())
        val viewModel = EditPreferencesViewModel(preferences, feed)
        assertTrue(viewModel.state.value.status is EditPreferencesStatus.LoadFailed)

        preferences.stored = Preferences(roles = listOf("Nurse"), aim = "Nurse").right()
        viewModel.onIntent(EditPreferencesIntent.RetryLoad)

        assertEquals(EditPreferencesStatus.Ready("Nurse"), viewModel.state.value.status)
    }

    @Test
    fun `saving stores the new sentence, syncs the feed, then closes`() {
        val preferences = FakePreferencesRepository(Preferences(roles = listOf("Nurse"), aim = "Nurse").right())
        val viewModel = EditPreferencesViewModel(preferences, feed)
        preferences.gate = CompletableDeferred()

        viewModel.onIntent(EditPreferencesIntent.Save("Kế toán ở Quận 7"))
        viewModel.onIntent(EditPreferencesIntent.Save("Kế toán ở Quận 7"))
        assertTrue(viewModel.state.value.form.sending)
        assertEquals(1, preferences.saved.size)
        assertEquals(listOf("Kế toán"), preferences.saved.single().roles)

        preferences.gate?.complete(Unit)

        assertEquals(listOf(FakeFeedRepository.SYNC), feed.calls)
        assertEquals(EditPreferencesStatus.Saved, viewModel.state.value.status)
    }

    @Test
    fun `a failed save keeps the editor open with an error`() {
        val preferences = FakePreferencesRepository(Preferences(roles = listOf("Nurse"), aim = "Nurse").right())
            .apply { saveAnswer = DataSourceError.ServerUnavailable.left() }
        val viewModel = EditPreferencesViewModel(preferences, feed)

        viewModel.onIntent(EditPreferencesIntent.Save("Kế toán ở Quận 7"))

        val state = viewModel.state.value
        assertEquals(EditPreferencesStatus.Ready("Nurse"), state.status)
        assertTrue(state.form.error != null && !state.form.sending)
        assertTrue(feed.calls.isEmpty())
    }
}
