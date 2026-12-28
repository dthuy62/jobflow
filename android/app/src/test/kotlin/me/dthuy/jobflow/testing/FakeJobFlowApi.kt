package me.dthuy.jobflow.testing

import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.CvDto
import me.dthuy.jobflow.data.remote.dto.CvImportDto
import me.dthuy.jobflow.data.remote.dto.CvUpdateRequest
import me.dthuy.jobflow.data.remote.dto.DeviceUpdateRequest
import me.dthuy.jobflow.data.remote.dto.FeedPageDto
import me.dthuy.jobflow.data.remote.dto.HealthDto
import me.dthuy.jobflow.data.remote.dto.JobDto
import me.dthuy.jobflow.data.remote.dto.PreferencesDto
import me.dthuy.jobflow.data.remote.dto.TrackerEntryDto
import me.dthuy.jobflow.data.remote.dto.TrackerPageDto
import me.dthuy.jobflow.data.remote.dto.TrackerUpdateRequest
import okhttp3.RequestBody
import retrofit2.Response

/** Fails every call; a test overrides only the calls it expects. */
open class FakeJobFlowApi : JobFlowApi {
    override suspend fun getHealth(): Response<HealthDto> = error("not used")

    override suspend fun getPreferences(): PreferencesDto = error("not used")

    override suspend fun putPreferences(preferences: PreferencesDto): PreferencesDto = error("not used")

    override suspend fun getFeed(cursor: String?, markSeen: Boolean?): FeedPageDto = error("not used")

    override suspend fun getJob(jobId: String): JobDto = error("not used")

    override suspend fun putDevice(installationId: String, request: DeviceUpdateRequest): Unit = error("not used")

    override suspend fun putTracker(jobId: String, request: TrackerUpdateRequest): Response<TrackerEntryDto> =
        error("not used")

    override suspend fun deleteTracker(jobId: String, updatedAt: String): Unit = error("not used")

    override suspend fun getTracker(cursor: String?, limit: Int?): TrackerPageDto = error("not used")

    override suspend fun getCv(): CvDto = error("not used")

    override suspend fun putCv(request: CvUpdateRequest): CvDto = error("not used")

    override suspend fun importCv(pdf: RequestBody): CvImportDto = error("not used")
}
