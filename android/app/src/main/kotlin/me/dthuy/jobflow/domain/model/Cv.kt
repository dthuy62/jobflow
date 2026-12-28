package me.dthuy.jobflow.domain.model

import java.time.Instant

/** `CV_MARKDOWN_MAX_CHARS` of the hosted contract: the longest text `PUT /me/cv` takes. */
const val CV_MARKDOWN_MAX_CHARS = 200_000

/** The user's CV as text. Never log one: `toString` carries the whole text. */
data class Cv(val markdown: String, val updatedAt: Instant)
