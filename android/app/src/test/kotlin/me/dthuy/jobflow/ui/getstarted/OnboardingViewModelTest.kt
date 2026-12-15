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
class OnboardingViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a user without preferences gets Get Started`() {
        val viewModel = OnboardingViewModel(FakePreferencesRepository())

        assertEquals(OnboardingStatus.Required, viewModel.state.value.status)
    }

    @Test
    fun `a user with preferences goes straight to the tabs`() {
        val viewModel = OnboardingViewModel(FakePreferencesRepository(Preferences(roles = listOf("Nurse")).right()))

        assertEquals(OnboardingStatus.Completed, viewModel.state.value.status)
    }

    @Test
    fun `a failed check can be retried and never shows Get Started`() {
        val repository = FakePreferencesRepository(DataSourceError.NetworkUnavailable.left())
        val viewModel = OnboardingViewModel(repository)

        val status = viewModel.state.value.status
        assertEquals(ErrorAction.Retry, (status as OnboardingStatus.CheckFailed).error.action)

        repository.stored = Preferences(roles = listOf("Nurse")).right()
        viewModel.onIntent(OnboardingIntent.RetryCheck)

        assertEquals(OnboardingStatus.Completed, viewModel.state.value.status)
        assertEquals(2, repository.getCalls)
    }

    @Test
    fun `sending saves what the sentence says, then opens the tabs`() {
        val repository = FakePreferencesRepository()
        val viewModel = OnboardingViewModel(repository)
        repository.gate = CompletableDeferred()

        viewModel.onIntent(OnboardingIntent.Send("Kế toán ở Quận 7, từ 20 triệu"))
        viewModel.onIntent(OnboardingIntent.Send("Kế toán ở Quận 7, từ 20 triệu"))

        assertTrue(viewModel.state.value.form.sending)
        assertEquals(1, repository.saved.size)
        assertEquals(listOf("Kế toán"), repository.saved.single().roles)

        repository.gate?.complete(Unit)

        assertEquals(OnboardingStatus.Completed, viewModel.state.value.status)
    }

    @Test
    fun `a failed send keeps the sentence screen with an error`() {
        val repository = FakePreferencesRepository().apply { saveAnswer = DataSourceError.ServerUnavailable.left() }
        val viewModel = OnboardingViewModel(repository)

        viewModel.onIntent(OnboardingIntent.Send("Android developer"))

        val state = viewModel.state.value
        assertEquals(OnboardingStatus.Required, state.status)
        assertEquals(false, state.form.sending)
        assertEquals(ErrorAction.Retry, state.form.error?.action)
    }

    @Test
    fun `a sentence without a role sends nothing`() {
        val repository = FakePreferencesRepository()
        val viewModel = OnboardingViewModel(repository)

        viewModel.onIntent(OnboardingIntent.Send("tìm việc ở Đà Nẵng"))

        assertTrue(repository.saved.isEmpty())
        assertEquals(OnboardingStatus.Required, viewModel.state.value.status)
    }
}
