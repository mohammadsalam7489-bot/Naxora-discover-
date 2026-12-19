package com.example.ffmusic

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Dedicated Room entity stored in its own isolated SQLite database (`naxora_ff_music_db`).
 * Never mixed with Naxora's regular music library.
 */
@Entity(tableName = "ff_tracks")
data class FfTrackEntity(
    @PrimaryKey val id: String,
    val number: Int,
    val title: String,
    val artist: String,
    val categoryId: String,
    val artworkUrl: String? = null,
    val streamUrl: String? = null,
    val localAudioUri: String? = null,
    val sourceLabel: String = "Online",
    val durationMs: Long = 0L,
    val isVerified: Boolean = false,
    val lastResolvedAtMs: Long = 0L
) {
    fun toDomain(): FfMusicTrack {
        val category = FfMusicCategory.entries.firstOrNull { it.id == categoryId }
            ?: FfMusicCategory.BRAZILIAN_PHONK
        return FfMusicTrack(
            id = id,
            number = number,
            title = title,
            artist = artist,
            category = category,
            albumArtworkUrl = artworkUrl,
            licensedStreamUrl = streamUrl,
            localAudioUri = localAudioUri,
            isVerified = isVerified,
            durationMillis = durationMs,
            sourceLabel = sourceLabel
        )
    }

    companion object {
        fun fromDomain(track: FfMusicTrack): FfTrackEntity = FfTrackEntity(
            id = track.id,
            number = track.number,
            title = track.title,
            artist = track.artist,
            categoryId = track.category.id,
            artworkUrl = track.albumArtworkUrl,
            streamUrl = track.licensedStreamUrl,
            localAudioUri = track.localAudioUri,
            sourceLabel = track.sourceLabel,
            durationMs = track.durationMillis,
            isVerified = track.isVerified,
            lastResolvedAtMs = 0L
        )
    }
}

@Dao
interface FfTrackDao {
    @Query("SELECT * FROM ff_tracks ORDER BY number ASC")
    fun observeAll(): Flow<List<FfTrackEntity>>

    @Query("SELECT * FROM ff_tracks ORDER BY number ASC")
    suspend fun getAll(): List<FfTrackEntity>

    @Query("SELECT * FROM ff_tracks WHERE id = :trackId LIMIT 1")
    suspend fun getById(trackId: String): FfTrackEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(tracks: List<FfTrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(track: FfTrackEntity)

    @Query(
        "UPDATE ff_tracks SET streamUrl = :streamUrl, artworkUrl = COALESCE(:artworkUrl, artworkUrl), " +
            "artist = CASE WHEN artist = '' AND :artist != '' THEN :artist ELSE artist END, " +
            "durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, " +
            "sourceLabel = :sourceLabel, lastResolvedAtMs = :resolvedAtMs WHERE id = :trackId"
    )
    suspend fun updateResolvedOnlineStream(
        trackId: String,
        streamUrl: String,
        artworkUrl: String?,
        artist: String,
        durationMs: Long,
        sourceLabel: String,
        resolvedAtMs: Long
    )

    @Query(
        "UPDATE ff_tracks SET streamUrl = NULL, lastResolvedAtMs = 0, " +
            "sourceLabel = CASE WHEN localAudioUri IS NOT NULL AND localAudioUri != '' THEN 'Local' ELSE 'Online' END " +
            "WHERE id = :trackId"
    )
    suspend fun clearCachedStream(trackId: String)

    @Query(
        "UPDATE ff_tracks SET localAudioUri = :localUri, sourceLabel = 'Local', isVerified = 1 WHERE id = :trackId"
    )
    suspend fun updateLocalAudio(trackId: String, localUri: String)

    @Query(
        "UPDATE ff_tracks SET title = :title, artist = :artist, streamUrl = :streamUrl, " +
            "artworkUrl = :artworkUrl, isVerified = :isVerified, " +
            "sourceLabel = CASE WHEN localAudioUri IS NOT NULL AND localAudioUri != '' THEN 'Local' " +
            "WHEN :streamUrl IS NOT NULL AND :streamUrl != '' THEN 'Stream' ELSE 'Online' END " +
            "WHERE id = :trackId"
    )
    suspend fun updateTrackManual(
        trackId: String,
        title: String,
        artist: String,
        streamUrl: String?,
        artworkUrl: String?,
        isVerified: Boolean
    )

    @Query(
        "UPDATE ff_tracks SET streamUrl = NULL, localAudioUri = NULL, artworkUrl = NULL, " +
            "isVerified = 0, sourceLabel = 'Online', lastResolvedAtMs = 0 WHERE id = :trackId"
    )
    suspend fun clearTrackLinks(trackId: String)

    @Query("SELECT COUNT(*) FROM ff_tracks")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(number), 50) FROM ff_tracks")
    suspend fun maxNumber(): Int

    @Query("DELETE FROM ff_tracks WHERE id = :trackId AND id LIKE 'ff_custom_%'")
    suspend fun deleteCustomTrack(trackId: String)
}

@Database(
    entities = [FfTrackEntity::class],
    version = 1,
    exportSchema = false
)
abstract class FfMusicDatabase : RoomDatabase() {
    abstract fun ffTrackDao(): FfTrackDao

    companion object {
        const val DB_NAME = "naxora_ff_music_db"

        @Volatile
        private var instance: FfMusicDatabase? = null
        private val seedMutex = Mutex()

        fun getInstance(context: Context): FfMusicDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FfMusicDatabase::class.java,
                    DB_NAME
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }

        /**
         * Ensures all 50 FF tracks exist inside `naxora_ff_music_db` without overwriting
         * previously cached online streams or user-linked local audio files.
         */
        suspend fun ensureSeeded(context: Context): FfTrackDao {
            val dao = getInstance(context).ffTrackDao()
            if (dao.count() < FfMusicCatalog.candidateTracks.size) {
                seedMutex.withLock {
                    if (dao.count() < FfMusicCatalog.candidateTracks.size) {
                        val seeds = FfMusicCatalog.candidateTracks.map { FfTrackEntity.fromDomain(it) }
                        dao.insertMissing(seeds)
                    }
                }
            }
            return dao
        }

        fun observeLibrary(context: Context): Flow<List<FfMusicTrack>> {
            val dao = getInstance(context).ffTrackDao()
            return dao.observeAll().map { entities ->
                if (entities.isEmpty()) {
                    FfMusicCatalog.candidateTracks
                } else {
                    entities.map { it.toDomain() }
                }
            }
        }

        suspend fun getLibrary(context: Context): List<FfMusicTrack> {
            val dao = ensureSeeded(context)
            return dao.getAll().map { it.toDomain() }
        }

        /**
         * Saves a user-searched online phonk permanently into `naxora_ff_music_db`
         * so it appears right alongside the 50 gaming tracks inside Free Fire.
         */
        suspend fun saveOnlineCandidate(
            context: Context,
            candidate: FfOnlineCandidate
        ): FfMusicTrack {
            val dao = ensureSeeded(context)
            val customId = FfOnlineMusicResolver.buildCustomTrackId(candidate)
            val existing = dao.getById(customId)
            val number = existing?.number ?: (dao.maxNumber() + 1)
            val entity = FfTrackEntity(
                id = customId,
                number = number,
                title = candidate.title.trim(),
                artist = candidate.artist.trim(),
                categoryId = FfMusicCategory.MORE_GAMING_BEATS.id,
                artworkUrl = candidate.artworkUrl,
                streamUrl = candidate.streamUrl,
                localAudioUri = null,
                sourceLabel = candidate.sourceLabel,
                durationMs = candidate.durationMs,
                isVerified = true,
                lastResolvedAtMs = System.currentTimeMillis()
            )
            dao.upsert(entity)
            return entity.toDomain()
        }
    }
}
