package me.dthuy.jobflow.domain.repository

import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.model.Cv

interface CvRepository {
    /**
     * The signed-in user's CV text that is on this device only: read from a PDF or edited here, and not saved yet.
     * Null when there is none.
     */
    val draft: Flow<String?>

    /** The saved CV, or null before the first save. */
    suspend fun get(): Either<DataSourceError, Cv?>

    /**
     * Reads the text of the PDF at [uri], a document the user picked with the system picker, and keeps it as the
     * [draft]. A file over the upload limit is refused without being sent. The server stores nothing until [save].
     */
    suspend fun importPdf(uri: String): Either<DataSourceError, Unit>

    /**
     * Keeps [markdown] as the [draft], so an edit outlives the app being closed. Text with nothing in it is no
     * draft: it would hide the saved CV and could not be saved.
     */
    suspend fun saveDraft(markdown: String): Either<DataSourceError, Unit>

    /** Drops the [draft]. The saved CV, if there is one, is what shows again. */
    suspend fun discardDraft(): Either<DataSourceError, Unit>

    /**
     * Replaces the saved CV and returns what the server stored. [markdown] is kept as the [draft] first and dropped
     * only once the server has it, so a failed save loses nothing.
     */
    suspend fun save(markdown: String): Either<DataSourceError, Cv>
}
