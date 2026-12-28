package me.dthuy.jobflow.data.remote.dto

import java.time.Instant
import kotlinx.serialization.Serializable
import me.dthuy.jobflow.domain.model.Cv
import me.dthuy.jobflow.domain.model.MinimumSalary
import me.dthuy.jobflow.domain.model.Preferences

// Mirrors of the hosted contract; most are not read by a screen yet. Enums stay strings until a mapper needs them.

@Serializable
data class PreferencesDto(
    val roles: List<String>,
    val keywordsInclude: List<String>,
    val keywordsExclude: List<String>,
    val locations: List<String>,
    val remotePolicies: List<String>,
    val countries: List<String>,
    val minimumSalary: MinimumSalaryDto?,
    val seniority: List<String>,
    val aim: String?,
)

@Serializable
data class MinimumSalaryDto(val amount: Double, val currency: String, val period: String)

fun PreferencesDto.toDomain() = Preferences(
    roles, keywordsInclude, keywordsExclude, locations, remotePolicies, countries,
    minimumSalary?.let { MinimumSalary(it.amount, it.currency, it.period) }, seniority, aim,
)

fun Preferences.toDto() = PreferencesDto(
    roles, keywordsInclude, keywordsExclude, locations, remotePolicies, countries,
    minimumSalary?.let { MinimumSalaryDto(it.amount, it.currency, it.period) }, seniority, aim,
)

@Serializable
data class CvDto(val markdown: String, val updatedAt: String)

fun CvDto.toDomain() = Cv(markdown, Instant.parse(updatedAt))

@Serializable
data class CvImportDto(val markdown: String)

@Serializable
data class CvUpdateRequest(val markdown: String)

@Serializable
data class SalaryDto(val min: Double?, val max: Double?, val currency: String?, val period: String?)

@Serializable
data class JobSummaryDto(
    val jobId: String,
    val title: String,
    val company: String,
    val location: String?,
    val remotePolicy: String,
    val salary: SalaryDto?,
    val url: String,
    val firstSeenAt: String,
    val closed: Boolean,
)

@Serializable
data class JobDto(
    val jobId: String,
    val title: String,
    val company: String,
    val location: String?,
    val remotePolicy: String,
    val salary: SalaryDto?,
    val url: String,
    val firstSeenAt: String,
    val closed: Boolean,
    val source: String,
    val externalId: String?,
    val acceptedCountries: List<String>,
    val acceptedTimezones: List<String>,
    val descriptionText: String,
    val lastSeenAt: String,
)

@Serializable
data class MatchReasonDto(val code: String, val values: List<String>)

@Serializable
data class FeedEvaluationDto(val evaluationId: String, val stage: String, val score: Double?)

@Serializable
data class FeedItemDto(
    val job: JobSummaryDto,
    val reasons: List<String>,
    val matchReasons: List<MatchReasonDto>,
    val matchScore: Long,
    val evaluation: FeedEvaluationDto?,
    val trackerStatus: String?,
    val matchedAt: String,
)

@Serializable
data class FeedOverviewDto(val newCount: Long, val totalCount: Long, val jobsConsidered: Long, val lastScanAt: String?)

@Serializable
data class FeedPageDto(
    val items: List<FeedItemDto>,
    val nextCursor: String?,
    val state: String,
    val overview: FeedOverviewDto?,
)

@Serializable
data class TrackerEntryDto(val job: JobSummaryDto, val status: String, val updatedAt: String)

@Serializable
data class TrackerPageDto(val items: List<TrackerEntryDto>, val nextCursor: String?)

@Serializable
data class TrackerUpdateRequest(val status: String, val updatedAt: String)

@Serializable
data class CompanyDto(val companyId: String, val name: String?, val careersUrl: String)

@Serializable
data class CompanyCreateRequest(val careersUrl: String)

@Serializable
data class DeviceUpdateRequest(val fcmToken: String)

/** Development only: a test push to the caller's own devices. `count` is for `new_matches`; null is left out. */
@Serializable
data class DevPushRequest(val type: String, val count: Long? = null)

/** What became of a test push: `queued`, `sending`, `sent` or `failed`, with FCM's code in `error`. */
@Serializable
data class DevPushDto(val id: String, val state: String, val sent: Long, val removedTokens: Long, val error: String?)

@Serializable
data class EvaluationDto(
    val evaluationId: String,
    val jobId: String,
    val stage: String,
    val createdAt: String,
    val updatedAt: String,
    val result: EvaluationResultDto?,
    val failureMessage: String?,
    val failureCode: String?,
)

@Serializable
data class EvaluationResultDto(
    val score: Double,
    val summary: String,
    val reportMarkdown: String,
    val aiGenerated: Boolean,
)

@Serializable
data class EntitlementDto(val plan: String, val features: List<String>, val quotas: List<QuotaDto>)

@Serializable
data class QuotaDto(val feature: String, val used: Long, val limit: Long, val resetsAt: String?)

@Serializable
data class PurchaseRequest(val productId: String, val purchaseToken: String)
