package me.dthuy.jobflow.ui.inputs

import androidx.compose.runtime.snapshots.Snapshot
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.Cv
import me.dthuy.jobflow.testing.FakeCvRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CvReviewViewModelTest {
    private val saved = Cv("Sample Person\nStaff nurse", Instant.parse("2026-11-02T08:00:00Z"))
    private val ready = CvReviewStatus.Ready()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `opens with the draft, which is newer than what the server holds`() = runTest {
        val repository = FakeCvRepository(saved.right()).apply { draft.value = "Edited" }

        val vm = CvReviewViewModel(repository)

        assertEquals("Edited", vm.text.text.toString())
        assertEquals(CvReviewUiState(ready, unsaved = true), vm.uiState.value)
        assertEquals(0, repository.getCalls)
    }

    @Test
    fun `without a draft it opens with the saved CV, and opening is no edit`() = runTest {
        val repository = FakeCvRepository(saved.right())

        val vm = CvReviewViewModel(repository)
        Snapshot.sendApplyNotifications()

        assertEquals(saved.markdown, vm.text.text.toString())
        assertEquals(CvReviewUiState(ready, unsaved = false), vm.uiState.value)
        assertEquals(null, repository.draft.value)
    }

    @Test
    fun `an edit is kept as the draft`() = runTest {
        val repository = FakeCvRepository(saved.right())
        val vm = CvReviewViewModel(repository)

        type(vm, ", RN")

        assertEquals("Sample Person\nStaff nurse, RN", repository.draft.value)
        assertEquals(CvReviewUiState(ready, unsaved = true), vm.uiState.value)
    }

    @Test
    fun `save sends the text on screen, then the screen closes`() = runTest {
        val repository = FakeCvRepository().apply {
            draft.value = "Edited"
            gate = CompletableDeferred()
        }
        val vm = CvReviewViewModel(repository)

        vm.onSave()
        vm.onSave()
        assertEquals(CvReviewStatus.Ready(saving = true), vm.uiState.value.status)

        repository.gate?.complete(Unit)
        assertEquals(CvReviewUiState(CvReviewStatus.Saved, unsaved = false), vm.uiState.value)
        assertEquals(listOf("Edited"), repository.saved)
    }

    @Test
    fun `a failed save says why and keeps the text`() = runTest {
        val repository = FakeCvRepository().apply {
            draft.value = "Edited"
            saveAnswer = DataSourceError.NetworkUnavailable.left()
        }
        val vm = CvReviewViewModel(repository)

        vm.onSave()

        val failed = CvReviewStatus.Ready(saveError = DataSourceError.NetworkUnavailable)
        assertEquals(CvReviewUiState(failed, unsaved = true), vm.uiState.value)
        assertEquals("Edited", vm.text.text.toString())
        assertEquals("Edited", repository.draft.value)
    }

    @Test
    fun `text with nothing in it is not sent`() = runTest {
        val repository = FakeCvRepository().apply { draft.value = " \n " }
        val vm = CvReviewViewModel(repository)

        vm.onSave()

        assertEquals(emptyList<String>(), repository.saved)
        assertEquals(ready, vm.uiState.value.status)
    }

    @Test
    fun `discarding drops the draft and closes the screen`() = runTest {
        val repository = FakeCvRepository(saved.right()).apply { draft.value = "Sample Person\nStaff nurse x" }
        val vm = CvReviewViewModel(repository)

        vm.onDiscard()

        assertEquals(null, repository.draft.value)
        assertEquals(CvReviewUiState(CvReviewStatus.Discarded, unsaved = false), vm.uiState.value)
        assertEquals(emptyList<String>(), repository.saved)
    }

    @Test
    fun `a failed load can be tried again`() = runTest {
        val repository = FakeCvRepository(DataSourceError.NetworkUnavailable.left())
        val vm = CvReviewViewModel(repository)
        assertEquals(CvReviewStatus.LoadFailed(DataSourceError.NetworkUnavailable), vm.uiState.value.status)

        repository.stored = saved.right()
        vm.onRetry()

        assertEquals(ready, vm.uiState.value.status)
        assertEquals(saved.markdown, vm.text.text.toString())
    }

    // Outside a composition nothing sends snapshot changes to observers, so the test does.
    private fun type(vm: CvReviewViewModel, added: String) {
        vm.text.edit { append(added) }
        Snapshot.sendApplyNotifications()
    }
}
