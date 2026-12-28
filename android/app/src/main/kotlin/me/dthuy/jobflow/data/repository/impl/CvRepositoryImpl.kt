package me.dthuy.jobflow.data.repository.impl

import android.content.Context
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.CoreErrorMapper
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.DispatcherProvider
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.flatMap
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.map
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.core.network.ApiErrorMapper
import me.dthuy.jobflow.data.local.dao.CvDraftDao
import me.dthuy.jobflow.data.local.entity.CvDraftEntity
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.CvUpdateRequest
import me.dthuy.jobflow.data.remote.dto.toDomain
import me.dthuy.jobflow.domain.auth.AuthenticationService
import me.dthuy.jobflow.domain.model.Cv
import me.dthuy.jobflow.domain.repository.CvRepository
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.buffer
import okio.source

private val PDF = "application/pdf".toMediaType()

/** `CV_UPLOAD_MAX_BYTES` of the hosted contract. */
const val CV_UPLOAD_MAX_BYTES = 5L * 1024 * 1024

// Only the API's own code: a 404 from an older server or a proxy says nothing about the user's CV.
private val NO_CV = DataSourceError.ApiRejected(ApiErrorCode.NOT_FOUND)

// The API's answer to a file this large (413), given here without sending it.
private val TOO_LARGE = DataSourceError.ApiRejected(ApiErrorCode.PAYLOAD_TOO_LARGE)

/**
 * The server holds the saved CV, encrypted, and this device keeps no copy of it. Only text the server does not have
 * yet is written here, as the draft, in the app's private database. The picked file itself is read into memory and
 * never written.
 */
class CvRepositoryImpl @Inject constructor(
    private val api: JobFlowApi,
    @param:ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider,
    private val dao: CvDraftDao,
    private val authentication: AuthenticationService,
) : CvRepository {
    @OptIn(ExperimentalCoroutinesApi::class)
    override val draft: Flow<String?> = authentication.session.flatMapLatest { session ->
        session.userId?.let { dao.observe(it.value) } ?: flowOf(null)
    }

    override suspend fun get(): Either<DataSourceError, Cv?> =
        Either.catch(onError = ApiErrorMapper::map) { api.getCv().toDomain() }
            .fold(onLeft = { if (it == NO_CV) null.right() else it.left() }, onRight = { it.right() })

    override suspend fun importPdf(uri: String): Either<DataSourceError, Unit> {
        val owner = owner() ?: return DataSourceError.SessionExpired.left()
        return read(uri)
            .flatMap { pdf ->
                Either.catch(onError = ApiErrorMapper::map) { api.importCv(pdf.toRequestBody(PDF)).markdown }
            }
            // The answer belongs to whoever sent the file: never keep it for a user who signed in meanwhile.
            .flatMap { if (owner() == owner) keep(owner, it) else DataSourceError.SessionExpired.left() }
    }

    override suspend fun saveDraft(markdown: String): Either<DataSourceError, Unit> {
        val owner = owner() ?: return DataSourceError.SessionExpired.left()
        return if (markdown.isBlank()) drop(owner) else keep(owner, markdown)
    }

    override suspend fun discardDraft(): Either<DataSourceError, Unit> {
        val owner = owner() ?: return DataSourceError.SessionExpired.left()
        return drop(owner)
    }

    override suspend fun save(markdown: String): Either<DataSourceError, Cv> {
        val owner = owner() ?: return DataSourceError.SessionExpired.left()
        return keep(owner, markdown)
            .flatMap { Either.catch(onError = ApiErrorMapper::map) { api.putCv(CvUpdateRequest(markdown)).toDomain() } }
            .flatMap { cv -> drop(owner).map { cv } }
    }

    private fun owner(): String? = authentication.session.value.userId?.value

    private suspend fun keep(owner: String, markdown: String): Either<DataSourceError, Unit> =
        Either.catch(onError = CoreErrorMapper::map) { dao.upsert(CvDraftEntity(owner, markdown)) }

    private suspend fun drop(owner: String): Either<DataSourceError, Unit> =
        Either.catch(onError = CoreErrorMapper::map) { dao.delete(owner) }

    // The size a document provider reports is its own claim, so the read itself stops one byte past the limit.
    // The provider is another app's code: whatever it throws means "this file cannot be read", never a bug here,
    // and its messages carry the file's address, so none of them is mapped, logged or reported.
    private suspend fun read(uri: String): Either<DataSourceError, ByteArray> = withContext(dispatchers.io) {
        Either.catch(onError = { DataSourceError.StorageUnavailable }) {
            val stream = context.contentResolver.openInputStream(uri.toUri()) ?: throw FileNotFoundException()
            stream.source().buffer().use { file ->
                if (file.request(CV_UPLOAD_MAX_BYTES + 1)) null else file.readByteArray()
            }
        }.flatMap { it?.right() ?: TOO_LARGE.left() }
    }
}
