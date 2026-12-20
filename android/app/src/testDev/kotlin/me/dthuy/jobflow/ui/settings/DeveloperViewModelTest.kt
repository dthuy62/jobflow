package me.dthuy.jobflow.ui.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.devpush.DevPushOutcome
import me.dthuy.jobflow.domain.devpush.DevPushRepository
import me.dthuy.jobflow.domain.devpush.DevPushState
import me.dthuy.jobflow.domain.devpush.DevPushType
import me.dthuy.jobflow.ui.components.toUiError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeveloperViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val repository = FakeDevPushRepository()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the push reaching this phone is the proof, so the server is never asked`() = runTest(dispatcher) {
        val vm = DeveloperViewModel(repository)

        vm.onSend()
        assertEquals(DevPushStatus.Waiting, vm.uiState.value.status)
        repository.arrivals.emit(Unit)

        assertEquals(DevPushStatus.Received, vm.uiState.value.status)
        assertEquals(listOf(DevPushType.NEW_MATCHES), repository.sent)
        assertEquals(0, repository.statusCalls)
    }

    @Test
    fun `asks the server once, only after 20 s without the push`() = runTest(dispatcher) {
        repository.outcome = DevPushOutcome(DevPushState.SENT, sent = 1, error = null).right()
        val vm = DeveloperViewModel(repository)

        vm.onSend()
        advanceTimeBy(19_900)
        assertEquals(0, repository.statusCalls)
        advanceTimeBy(200)

        assertEquals(DevPushStatus.SentNotReceived(devices = 1), vm.uiState.value.status)
        assertEquals(1, repository.statusCalls)
    }

    @Test
    fun `shows FCM's code when the server failed, even while it retries`() = runTest(dispatcher) {
        repository.outcome = DevPushOutcome(DevPushState.QUEUED, sent = 0, error = "403 SENDER_ID_MISMATCH").right()
        val vm = DeveloperViewModel(repository)

        vm.onSend()
        advanceTimeBy(20_100)

        assertEquals(DevPushStatus.Failed("403 SENDER_ID_MISMATCH"), vm.uiState.value.status)
    }

    @Test
    fun `a push the worker has not picked up says so`() = runTest(dispatcher) {
        repository.outcome = DevPushOutcome(DevPushState.QUEUED, sent = 0, error = null).right()
        val vm = DeveloperViewModel(repository)

        vm.onSend()
        advanceTimeBy(20_100)

        assertEquals(DevPushStatus.StillQueued, vm.uiState.value.status)
    }

    @Test
    fun `a push the worker is still sending is not blamed on the worker`() = runTest(dispatcher) {
        repository.outcome = DevPushOutcome(DevPushState.SENDING, sent = 0, error = null).right()
        val vm = DeveloperViewModel(repository)

        vm.onSend()
        advanceTimeBy(20_100)

        assertEquals(DevPushStatus.StillSending, vm.uiState.value.status)
    }

    @Test
    fun `a send the server refused shows the error and waits for nothing`() = runTest(dispatcher) {
        repository.sendResult = DataSourceError.NetworkUnavailable.left()
        val vm = DeveloperViewModel(repository)

        vm.onSend()

        assertEquals(DevPushStatus.Error(DataSourceError.NetworkUnavailable.toUiError()), vm.uiState.value.status)
        assertEquals(0, repository.statusCalls)
    }

    @Test
    fun `sends the chosen type, and a second tap while waiting sends nothing`() = runTest(dispatcher) {
        val vm = DeveloperViewModel(repository)

        vm.onTypeChosen(DevPushType.FEED_READY)
        vm.onSend()
        vm.onSend()

        assertEquals(DevPushType.FEED_READY, vm.uiState.value.type)
        assertEquals(listOf(DevPushType.FEED_READY), repository.sent)
    }
}

private class FakeDevPushRepository : DevPushRepository {
    override val arrivals = MutableSharedFlow<Unit>()
    var sendResult: Either<DataSourceError, String> = "push-1".right()
    var outcome: Either<DataSourceError, DevPushOutcome> =
        DevPushOutcome(DevPushState.SENT, sent = 1, error = null).right()
    val sent = mutableListOf<DevPushType>()
    var statusCalls = 0

    override suspend fun send(type: DevPushType): Either<DataSourceError, String> {
        sent += type
        return sendResult
    }

    override suspend fun status(id: String): Either<DataSourceError, DevPushOutcome> {
        statusCalls++
        return outcome
    }
}
