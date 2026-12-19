package com.example.ffmusic

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.ffMusicDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "naxora_ff_music_prefs"
)

/**
 * Persistent Jetpack DataStore repository for FF Music Mode preferences,
 * floating icon customization, independent volume, and authorized audio links.
 * Survives app closes and phone restarts until manually disabled by the user.
 */
object FfMusicPreferencesStore {
    private val KEY_ENABLED = booleanPreferencesKey("ff_mode_enabled")
    private val KEY_ICON_SIZE = stringPreferencesKey("ff_icon_size")
    private val KEY_ICON_ACCENT = stringPreferencesKey("ff_icon_accent")
    private val KEY_ICON_OPACITY = floatPreferencesKey("ff_icon_opacity")
    private val KEY_ICON_POS_X = floatPreferencesKey("ff_icon_pos_x")
    private val KEY_ICON_POS_Y = floatPreferencesKey("ff_icon_pos_y")
    private val KEY_ICON_HIDDEN = booleanPreferencesKey("ff_icon_hidden")
    private val KEY_MUSIC_VOLUME = floatPreferencesKey("ff_music_volume")
    private val KEY_SHUFFLE = booleanPreferencesKey("ff_shuffle_enabled")
    private val KEY_REPEAT = booleanPreferencesKey("ff_repeat_enabled")
    private val KEY_AUTO_START = booleanPreferencesKey("ff_auto_start_on_launch")
    private val KEY_MANIFEST_URL = stringPreferencesKey("ff_authorized_manifest_url")
    private val KEY_TRACK_OVERRIDES = stringPreferencesKey("ff_track_overrides_json")

    fun observe(context: Context): Flow<FfPreferencesState> =
        context.applicationContext.ffMusicDataStore.data.map { prefs ->
            prefs.toFfPreferencesState()
        }

    suspend fun getSnapshot(context: Context): FfPreferencesState =
        observe(context).first()

    suspend fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_ENABLED] = enabled
        }
    }

    suspend fun setIconSize(context: Context, size: FfIconSize) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_ICON_SIZE] = size.id
        }
    }

    suspend fun setIconAccent(context: Context, accent: FfIconAccent) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_ICON_ACCENT] = accent.id
        }
    }

    suspend fun setIconOpacity(context: Context, opacity: Float) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_ICON_OPACITY] = opacity.coerceIn(0.45f, 1.0f)
        }
    }

    suspend fun setIconPosition(context: Context, xFraction: Float, yFraction: Float) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_ICON_POS_X] = xFraction.coerceIn(0f, 1f)
            prefs[KEY_ICON_POS_Y] = yFraction.coerceIn(0.06f, 0.88f)
        }
    }

    suspend fun setIconHidden(context: Context, hidden: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_ICON_HIDDEN] = hidden
        }
    }

    suspend fun setMusicVolume(context: Context, volume: Float) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_MUSIC_VOLUME] = volume.coerceIn(0f, 1f)
        }
    }

    suspend fun setShuffle(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_SHUFFLE] = enabled
        }
    }

    suspend fun setRepeat(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_REPEAT] = enabled
        }
    }

    suspend fun setAutoStartOnFfLaunch(context: Context, autoStart: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_AUTO_START] = autoStart
        }
    }

    suspend fun setAuthorizedManifestUrl(context: Context, url: String) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_MANIFEST_URL] = url.trim()
        }
    }

    suspend fun updateTrackOverride(
        context: Context,
        trackId: String,
        transform: (FfTrackOverride) -> FfTrackOverride?
    ) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            val current = FfAudioMatcher.deserializeOverrides(prefs[KEY_TRACK_OVERRIDES]).toMutableMap()
            val updated = transform(current[trackId] ?: FfTrackOverride())
            if (updated == null) {
                current.remove(trackId)
            } else {
                current[trackId] = updated
            }
            prefs[KEY_TRACK_OVERRIDES] = FfAudioMatcher.serializeOverrides(current)
        }
    }

    suspend fun mergeTrackOverrides(
        context: Context,
        incoming: Map<String, FfTrackOverride>
    ) {
        if (incoming.isEmpty()) return
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            val current = FfAudioMatcher.deserializeOverrides(prefs[KEY_TRACK_OVERRIDES]).toMutableMap()
            incoming.forEach { (id, ov) ->
                val existing = current[id]
                current[id] = FfTrackOverride(
                    title = ov.title ?: existing?.title,
                    artist = ov.artist ?: existing?.artist,
                    artworkUrl = ov.artworkUrl ?: existing?.artworkUrl,
                    licensedStreamUrl = ov.licensedStreamUrl ?: existing?.licensedStreamUrl,
                    localAudioUri = ov.localAudioUri ?: existing?.localAudioUri,
                    isVerified = ov.isVerified || (existing?.isVerified == true)
                )
            }
            prefs[KEY_TRACK_OVERRIDES] = FfAudioMatcher.serializeOverrides(current)
        }
    }

    private fun Preferences.toFfPreferencesState(): FfPreferencesState = FfPreferencesState(
        enabled = this[KEY_ENABLED] ?: false,
        iconSize = FfIconSize.fromId(this[KEY_ICON_SIZE]),
        iconAccent = FfIconAccent.fromId(this[KEY_ICON_ACCENT]),
        iconOpacity = (this[KEY_ICON_OPACITY] ?: 0.94f).coerceIn(0.45f, 1.0f),
        iconPosXFraction = (this[KEY_ICON_POS_X] ?: 0.84f).coerceIn(0f, 1f),
        iconPosYFraction = (this[KEY_ICON_POS_Y] ?: 0.34f).coerceIn(0.06f, 0.88f),
        isIconHidden = this[KEY_ICON_HIDDEN] ?: false,
        musicVolume = (this[KEY_MUSIC_VOLUME] ?: 0.72f).coerceIn(0f, 1f),
        shuffleEnabled = this[KEY_SHUFFLE] ?: false,
        repeatEnabled = this[KEY_REPEAT] ?: true,
        autoStartOnFfLaunch = this[KEY_AUTO_START] ?: false,
        authorizedManifestUrl = this[KEY_MANIFEST_URL].orEmpty(),
        trackOverrides = FfAudioMatcher.deserializeOverrides(this[KEY_TRACK_OVERRIDES])
    )
}
