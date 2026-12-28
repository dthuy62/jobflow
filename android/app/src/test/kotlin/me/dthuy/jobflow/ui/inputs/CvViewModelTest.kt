package me.dthuy.jobflow.ui.inputs

import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.model.Cv
import me.dthuy.jobflow.testing.FIXED_CLOCK
import me.dthuy.jobflow.testing.FakeAuthenticationService
import me.dthuy.jobflow.testing.FakeCvRepository
import me.dthuy.jobflow.testing.MEMBER_ID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CvViewModelTest {
    private val savedAt = Instant.parse("2026-11-02T08:00:00Z")
    private val saved = Cv("# Sample Person\n\nStaff nurse,  Example Hospital.\n", savedAt)
    private val unreadable = DataSourceError.ApiRejected(ApiErrorCode.CV_UNREADABLE)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `opening shows the saved CV as a summary, not its text`() = runTest {
        val vm = CvViewModel(FakeCvRepository(saved.right()), FakeAuthenticationService())

        assertEquals(CvUiState(CvContent.Saved(words = 7, updatedAt = savedAt)), vm.uiState.value)
    }

    @Test
    fun `no CV yet asks for one`() = runTest {
        val vm = CvViewModel(FakeCvRepository(), FakeAuthenticationService())

        assertEquals(CvUiState(CvContent.Empty), vm.uiState.value)
    }

    @Test
    fun `a failed load can be tried again`() = runTest {
        val repository = FakeCvRepository(DataSourceError.NetworkUnavailable.left())
        val vm = CvViewModel(repository, FakeAuthenticationService())
        assertEquals(CvUiState(CvContent.Unavailable(DataSourceError.NetworkUnavailable)), vm.uiState.value)

        repository.stored = null.right()
        vm.onRetry()

        assertEquals(CvUiState(CvContent.Empty), vm.uiState.value)
        assertEquals(2, repository.getCalls)
    }

    @Test
    fun `a picked PDF is read, becomes the draft and opens its review once`() = runTest {
        val repository = FakeCvRepository().apply { gate = CompletableDeferred() }
        val vm = CvViewModel(repository, FakeAuthenticationService())

        vm.onPdfPicked("content://docs/1")
        assertEquals(CvUiState(CvContent.Reading), vm.uiState.value)

        repository.gate?.complete(Unit)
        assertEquals(CvUiState(CvContent.Draft(words = 3), openReview = true), vm.uiState.value)
        assertEquals(listOf("content://docs/1"), repository.picked)

        vm.onReviewOpened()
        assertEquals(CvUiState(CvContent.Draft(words = 3)), vm.uiState.value)
    }

    @Test
    fun `a file that cannot be used leaves what was there, with the reason`() = runTest {
        val repository = FakeCvRepository(saved.right()).apply { imported = unreadable.left() }
        val vm = CvViewModel(repository, FakeAuthenticationService())

        vm.onPdfPicked("content://docs/scan")

        assertEquals(CvUiState(CvContent.Saved(7, savedAt), importError = unreadable), vm.uiState.value)
    }

    @Test
    fun `the next pick clears the last reason`() = runTest {
        val repository = FakeCvRepository().apply { imported = unreadable.left() }
        val vm = CvViewModel(repository, FakeAuthenticationService())
        vm.onPdfPicked("content://docs/scan")

        repository.imported = "One two".right()
        vm.onPdfPicked("content://docs/text")

        assertEquals(CvUiState(CvContent.Draft(words = 2), openReview = true), vm.uiState.value)
    }

    @Test
    fun `a pick that failed for the network is sent again without picking`() = runTest {
        val repository = FakeCvRepository().apply { imported = DataSourceError.NetworkUnavailable.left() }
        val vm = CvViewModel(repository, FakeAuthenticationService())
        vm.onPdfPicked("content://docs/1")
        assertEquals(CvUiState(CvContent.Empty, importError = DataSourceError.NetworkUnavailable), vm.uiState.value)

        repository.imported = "One two".right()
        vm.onRetryPick()

        assertEquals(CvUiState(CvContent.Draft(words = 2), openReview = true), vm.uiState.value)
        assertEquals(listOf("content://docs/1", "content://docs/1"), repository.picked)
    }

    @Test
    fun `a pick that failed cannot be sent again over a draft made since`() = runTest {
        val repository = FakeCvRepository().apply { imported = DataSourceError.NetworkUnavailable.left() }
        val vm = CvViewModel(repository, FakeAuthenticationService())
        vm.onPdfPicked("content://docs/1")

        // The saved CV, edited on the review screen: text only this device has.
        repository.draft.value = "Edited on this device only"
        repository.imported = "One two three".right()
        vm.onRetryPick()

        assertEquals(CvUiState(CvContent.Draft(words = 5)), vm.uiState.value)
        assertEquals("Edited on this device only", repository.draft.value)
        assertEquals(listOf("content://docs/1"), repository.picked)
    }

    @Test
    fun `another user cannot send the last one's file again`() = runTest {
        val repository = FakeCvRepository().apply { imported = DataSourceError.NetworkUnavailable.left() }
        val authentication = FakeAuthenticationService()
        val vm = CvViewModel(repository, authentication)
        vm.onPdfPicked("content://docs/1")

        authentication.publish(Session.Member(MEMBER_ID))
        vm.onRetryPick()

        assertEquals(listOf("content://docs/1"), repository.picked)
    }

    @Test
    fun `a draft shows before what the server holds, and saving it shows the new saved CV`() = runTest {
        val repository = FakeCvRepository(saved.right()).apply { draft.value = "Edited text" }
        val vm = CvViewModel(repository, FakeAuthenticationService())
        assertEquals(CvUiState(CvContent.Draft(words = 2)), vm.uiState.value)

        // What the review screen does.
        repository.save("Edited text")

        assertEquals(CvUiState(CvContent.Saved(words = 2, updatedAt = FIXED_CLOCK.instant())), vm.uiState.value)
    }

    @Test
    fun `another user never sees the last one's CV`() = runTest {
        val repository = FakeCvRepository(saved.right())
        val authentication = FakeAuthenticationService()
        val vm = CvViewModel(repository, authentication)

        repository.stored = null.right()
        authentication.publish(Session.Member(MEMBER_ID))

        assertEquals(CvUiState(CvContent.Empty), vm.uiState.value)
    }

    @Test
    fun `a read that ends after the user changed is dropped`() = runTest {
        val repository = FakeCvRepository().apply { gate = CompletableDeferred() }
        val authentication = FakeAuthenticationService()
        val vm = CvViewModel(repository, authentication)
        vm.onPdfPicked("content://docs/1")

        authentication.publish(Session.Member(MEMBER_ID))
        repository.gate?.complete(Unit)

        assertEquals(CvUiState(CvContent.Empty), vm.uiState.value)
    }

    @Test
    fun `nobody signed in asks the server nothing`() = runTest {
        val repository = FakeCvRepository()
        val vm = CvViewModel(repository, FakeAuthenticationService(Session.SignedOut(canStartGuest = true)))

        assertEquals(CvUiState(CvContent.Loading), vm.uiState.value)
        assertEquals(0, repository.getCalls)
    }

    @Test
    fun `a file problem says what to pick instead`() {
        fun rejected(code: ApiErrorCode) = DataSourceError.ApiRejected(code).cvFileMessage()

        assertEquals(R.string.cv_error_not_pdf, rejected(ApiErrorCode.PAYLOAD_TOO_LARGE))
        assertEquals(R.string.cv_error_not_pdf, rejected(ApiErrorCode.UNSUPPORTED_MEDIA_TYPE))
        assertEquals(R.string.cv_error_no_text, rejected(ApiErrorCode.CV_UNREADABLE))
        assertEquals(null, rejected(ApiErrorCode.RATE_LIMITED))
        assertEquals(null, DataSourceError.NetworkUnavailable.cvFileMessage())
        // The import's local read is the picked file, so this is about the file, not the app's saved data.
        assertEquals(R.string.cv_error_unreadable_file, DataSourceError.StorageUnavailable.cvFileMessage())
    }
}
