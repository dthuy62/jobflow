package me.dthuy.jobflow.data.repository.impl

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.DispatcherProvider
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.network.ApiJson
import me.dthuy.jobflow.data.local.dao.CvDraftDao
import me.dthuy.jobflow.data.local.entity.CvDraftEntity
import me.dthuy.jobflow.data.remote.dto.CvDto
import me.dthuy.jobflow.data.remote.dto.CvImportDto
import me.dthuy.jobflow.data.remote.dto.CvUpdateRequest
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.model.Cv
import me.dthuy.jobflow.testing.FakeAuthenticationService
import me.dthuy.jobflow.testing.FakeJobFlowApi
import me.dthuy.jobflow.testing.GUEST_ID
import me.dthuy.jobflow.testing.MEMBER_ID
import me.dthuy.jobflow.testing.contractFixture
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import retrofit2.HttpException
import retrofit2.Response
import timber.log.Timber

// Robolectric: the picked file is read through the platform's ContentResolver.
@RunWith(RobolectricTestRunner::class)
class CvRepositoryImplTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val picked = Uri.parse("content://documents/cv")
    private val drafts = FakeCvDraftDao()
    private val authentication = FakeAuthenticationService()
    private val storedDto = ApiJson.decodeFromString<CvDto>(contractFixture("cv.valid.json"))
    private val stored = Cv(storedDto.markdown, Instant.parse("2026-11-02T08:00:00Z"))

    @Test
    fun `get returns the saved CV`() = runTest {
        val api = CvApi(get = { storedDto })

        assertEquals(Either.Right(stored), repository(api).get())
    }

    @Test
    fun `no CV yet is an answer, not an error`() = runTest {
        val api = CvApi(get = { throw httpError(404, contractFixture("errors/not-found.json")) })

        assertEquals(Either.Right(null), repository(api).get())
    }

    @Test
    fun `a 404 without the API's code stays an error`() = runTest {
        // An older server without the route, or a proxy's page: that says nothing about the user's CV.
        val api = CvApi(get = { throw httpError(404, "<html>Not Found</html>") })

        assertEquals(
            Either.Left(DataSourceError.ApiRejected(ApiErrorCode.UNKNOWN)),
            repository(api).get(),
        )
    }

    @Test
    fun `import sends the picked file's bytes as a PDF and keeps the text as the user's draft`() = runTest {
        val api = CvApi()
        val pdf = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x00, -1)
        pick(ByteArrayInputStream(pdf))

        val result = repository(api).importPdf(picked.toString())

        assertEquals(Either.Right(Unit), result)
        assertEquals(mapOf(GUEST_ID.value to "# Sample Person"), drafts.rows.value)
        val sent = api.imported.single()
        assertEquals("application/pdf", sent.contentType().toString())
        assertArrayEquals(pdf, Buffer().also(sent::writeTo).readByteArray())
    }

    @Test
    fun `a file of exactly the limit is sent`() = runTest {
        val api = CvApi()
        pick(ByteArrayInputStream(ByteArray(CV_UPLOAD_MAX_BYTES.toInt())))

        repository(api).importPdf(picked.toString())

        assertEquals(CV_UPLOAD_MAX_BYTES, api.imported.single().contentLength())
    }

    @Test
    fun `a file over the limit is refused without being sent`() = runTest {
        val api = CvApi()
        pick(ByteArrayInputStream(ByteArray(CV_UPLOAD_MAX_BYTES.toInt() + 1)))

        val result = repository(api).importPdf(picked.toString())

        assertEquals(Either.Left(DataSourceError.ApiRejected(ApiErrorCode.PAYLOAD_TOO_LARGE)), result)
        assertEquals(0, api.imported.size)
    }

    @Test
    fun `a file that cannot be read is an error, and nothing is sent`() = runTest {
        val api = CvApi()
        pick(object : InputStream() {
            override fun read(): Int = throw IOException("provider went away")
        })

        val result = repository(api).importPdf(picked.toString())

        assertEquals(Either.Left(DataSourceError.StorageUnavailable), result)
        assertEquals(0, api.imported.size)
    }

    @Test
    fun `a provider that refuses the file is an error, and the file's address reaches no log`() = runTest {
        // What the platform throws once the grant for a picked file is gone: its message names the file.
        val api = CvApi()
        shadowOf(context.contentResolver).registerInputStreamSupplier(picked) {
            throw SecurityException("Permission Denial: reading uri $picked requires ACTION_OPEN_DOCUMENT")
        }
        val logged = mutableListOf<String>()
        val tree = object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                logged += message
            }
        }
        Timber.plant(tree)

        val result = runCatching { repository(api).importPdf(picked.toString()) }
        Timber.uproot(tree)

        assertEquals(Result.success(Either.Left(DataSourceError.StorageUnavailable)), result)
        assertEquals(0, api.imported.size)
        assertEquals(emptyList<String>(), logged)
    }

    @Test
    fun `a PDF with no text keeps the API's code`() = runTest {
        val api = CvApi(import = { throw httpError(422, contractFixture("errors/cv-unreadable.json")) })
        pick(ByteArrayInputStream(byteArrayOf(1)))

        assertEquals(
            Either.Left(DataSourceError.ApiRejected(ApiErrorCode.CV_UNREADABLE)),
            repository(api).importPdf(picked.toString()),
        )
    }

    @Test
    fun `a text read for a user who is gone is not kept for the next one`() = runTest {
        val api = CvApi(import = {
            authentication.publish(Session.Member(MEMBER_ID))
            CvImportDto("# Sample Person")
        })
        pick(ByteArrayInputStream(byteArrayOf(1)))

        val result = repository(api).importPdf(picked.toString())

        assertEquals(Either.Left(DataSourceError.SessionExpired), result)
        assertEquals(emptyMap<String, String>(), drafts.rows.value)
    }

    @Test
    fun `the draft is the signed-in user's own`() = runTest {
        drafts.upsert(CvDraftEntity(GUEST_ID.value, "guest's draft"))
        val repository = repository(CvApi())
        assertEquals("guest's draft", repository.draft.first())

        authentication.publish(Session.Member(MEMBER_ID))

        assertEquals(null, repository.draft.first())
    }

    @Test
    fun `save sends the text, returns what the server stored and drops the draft`() = runTest {
        val api = CvApi()
        drafts.upsert(CvDraftEntity(GUEST_ID.value, "# Old"))

        val result = repository(api).save("# Edited")

        assertEquals(Either.Right(stored), result)
        assertEquals(CvUpdateRequest("# Edited"), api.saved.single())
        assertEquals(emptyMap<String, String>(), drafts.rows.value)
    }

    @Test
    fun `a failed save leaves the text as the draft`() = runTest {
        val api = CvApi(put = { throw IOException("offline") })

        val result = repository(api).save("# Edited")

        assertEquals(Either.Left(DataSourceError.NetworkUnavailable), result)
        assertEquals(mapOf(GUEST_ID.value to "# Edited"), drafts.rows.value)
    }

    @Test
    fun `a draft with no text left is dropped, so it cannot hide the saved CV`() = runTest {
        val repository = repository(CvApi())
        repository.saveDraft("# Edited")

        assertEquals(Either.Right(Unit), repository.saveDraft(" \n "))

        assertEquals(emptyMap<String, String>(), drafts.rows.value)
    }

    @Test
    fun `discarding drops the draft and sends nothing`() = runTest {
        val api = CvApi()
        val repository = repository(api)
        repository.saveDraft("# Edited")

        assertEquals(Either.Right(Unit), repository.discardDraft())

        assertEquals(null, repository.draft.first())
        assertEquals(0, api.saved.size)
    }

    @Test
    fun `nobody signed in has no draft to keep`() = runTest {
        authentication.publish(Session.SignedOut(canStartGuest = true))

        assertEquals(Either.Left(DataSourceError.SessionExpired), repository(CvApi()).saveDraft("text"))
        assertEquals(emptyMap<String, String>(), drafts.rows.value)
    }

    private fun repository(api: CvApi) = CvRepositoryImpl(api, context, TestDispatchers, drafts, authentication)

    private fun pick(file: InputStream) = shadowOf(context.contentResolver).registerInputStream(picked, file)

    private object TestDispatchers : DispatcherProvider {
        override val main = Dispatchers.Unconfined
        override val default = Dispatchers.Unconfined
        override val io = Dispatchers.Unconfined
    }

    private fun httpError(status: Int, body: String) = HttpException(Response.error<Any>(status, body.toResponseBody()))

    private inner class CvApi(
        private val get: () -> CvDto = { error("not used") },
        private val import: () -> CvImportDto = { CvImportDto("# Sample Person") },
        private val put: () -> CvDto = { storedDto },
    ) : FakeJobFlowApi() {
        val imported = mutableListOf<RequestBody>()
        val saved = mutableListOf<CvUpdateRequest>()

        override suspend fun getCv(): CvDto = get()

        override suspend fun importCv(pdf: RequestBody): CvImportDto {
            imported += pdf
            return import()
        }

        override suspend fun putCv(request: CvUpdateRequest): CvDto {
            saved += request
            return put()
        }
    }

    private class FakeCvDraftDao : CvDraftDao {
        val rows = MutableStateFlow(emptyMap<String, String>())

        override fun observe(ownerUserId: String): Flow<String?> = rows.map { it[ownerUserId] }

        override suspend fun upsert(draft: CvDraftEntity) {
            rows.value += draft.ownerUserId to draft.markdown
        }

        override suspend fun delete(ownerUserId: String) {
            rows.value -= ownerUserId
        }
    }
}
