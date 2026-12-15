package me.dthuy.jobflow.ui.getstarted

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.Preferences
import me.dthuy.jobflow.testing.FakePreferencesRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GetStartedViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a user without preferences gets Get Started`() {
        val viewModel = GetStartedViewModel(FakePreferencesRepository())

        assertEquals(StartStep.GET_STARTED, viewModel.state.value.step)
    }

    @Test
    fun `a user with preferences goes straight to the tabs`() {
        val viewModel = GetStartedViewModel(FakePreferencesRepository(Preferences(roles = listOf("Nurse")).right()))

        assertEquals(StartStep.DONE, viewModel.state.value.step)
    }

    @Test
    fun `a failed check can be retried and never shows Get Started`() {
        val repository = FakePreferencesRepository(DataSourceError.NetworkUnavailable.left())
        val viewModel = GetStartedViewModel(repository)

        assertEquals(StartStep.CHECK_FAILED, viewModel.state.value.step)
        assertEquals(ErrorAction.Retry, viewModel.state.value.checkError?.action)

        repository.stored = Preferences(roles = listOf("Nurse")).right()
        viewModel.onIntent(StartIntent.CheckAgain)

        assertEquals(StartStep.DONE, viewModel.state.value.step)
        assertEquals(2, repository.gets)
    }

    @Test
    fun `sending saves what the sentence says, then opens the tabs`() {
        val repository = FakePreferencesRepository()
        val viewModel = GetStartedViewModel(repository)
        repository.gate = CompletableDeferred()

        viewModel.onIntent(StartIntent.Send("Kế toán ở Quận 7, từ 20 triệu"))
        viewModel.onIntent(StartIntent.Send("Kế toán ở Quận 7, từ 20 triệu"))

        assertTrue(viewModel.state.value.screen.sending)
        assertEquals(1, repository.saved.size)
        assertEquals(listOf("Kế toán"), repository.saved.single().roles)

        repository.gate?.complete(Unit)

        assertEquals(StartStep.DONE, viewModel.state.value.step)
    }

    @Test
    fun `a failed send keeps the sentence screen with an error`() {
        val repository = FakePreferencesRepository().apply { saveResult = DataSourceError.ServerUnavailable.left() }
        val viewModel = GetStartedViewModel(repository)

        viewModel.onIntent(StartIntent.Send("Android developer"))

        val state = viewModel.state.value
        assertEquals(StartStep.GET_STARTED, state.step)
        assertEquals(false, state.screen.sending)
        assertEquals(ErrorAction.Retry, state.screen.error?.action)
    }

    @Test
    fun `a sentence without a role sends nothing`() {
        val repository = FakePreferencesRepository()
        val viewModel = GetStartedViewModel(repository)

        viewModel.onIntent(StartIntent.Send("tìm việc ở Đà Nẵng"))

        assertTrue(repository.saved.isEmpty())
        assertEquals(StartStep.GET_STARTED, viewModel.state.value.step)
    }
}
