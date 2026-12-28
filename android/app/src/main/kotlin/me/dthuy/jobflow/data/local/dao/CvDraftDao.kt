package me.dthuy.jobflow.data.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.data.local.entity.CvDraftEntity

@Dao
interface CvDraftDao {
    @Query("SELECT markdown FROM cv_drafts WHERE ownerUserId = :ownerUserId")
    fun observe(ownerUserId: String): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: CvDraftEntity)

    @Query("DELETE FROM cv_drafts WHERE ownerUserId = :ownerUserId")
    suspend fun delete(ownerUserId: String)
}
