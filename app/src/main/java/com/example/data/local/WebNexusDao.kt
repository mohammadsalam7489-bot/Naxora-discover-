package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WebNexusDao {
    @Query("SELECT * FROM websites ORDER BY name ASC")
    fun observeAllWebsites(): Flow<List<WebsiteEntity>>

    @Query("SELECT * FROM websites")
    suspend fun getAllWebsitesOnce(): List<WebsiteEntity>

    @Query("SELECT COUNT(*) FROM websites")
    suspend fun getWebsiteCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWebsites(websites: List<WebsiteEntity>)

    @Query("UPDATE websites SET isEnabled = :enabled, lastVerifiedDate = :checkedDate WHERE id = :id")
    suspend fun updateWebsiteStatus(id: String, enabled: Boolean, checkedDate: String)

    @Query("DELETE FROM websites")
    suspend fun clearAllWebsites()
}
