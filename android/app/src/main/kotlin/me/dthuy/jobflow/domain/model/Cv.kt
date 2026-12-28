package me.dthuy.jobflow.domain.model

import java.time.Instant

/** The user's CV as text. Never log one: `toString` carries the whole text. */
data class Cv(val markdown: String, val updatedAt: Instant)
