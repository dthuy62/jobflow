package me.dthuy.jobflow.data.local.entity

import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * One user's CV text that the server does not hold yet: read from a PDF or edited here. The row goes when it is
 * saved, so the saved CV itself is never kept on the device.
 */
@Entity(tableName = "cv_drafts")
data class CvDraftEntity(@PrimaryKey val ownerUserId: String, val markdown: String)
