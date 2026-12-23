package com.example.ffmusic

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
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
 * floating icon customization, Pro Gaming HUD overlays, independent volume, and authorized audio links.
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

    // Pro Gaming HUD & Sensitivity keys
    private val KEY_CROSSHAIR_ENABLED = booleanPreferencesKey("ff_crosshair_enabled")
    private val KEY_CROSSHAIR_STYLE = stringPreferencesKey("ff_crosshair_style")
    private val KEY_CROSSHAIR_ACCENT = stringPreferencesKey("ff_crosshair_accent")
    private val KEY_CROSSHAIR_SIZE_DP = intPreferencesKey("ff_crosshair_size_dp")
    private val KEY_TELEMETRY_HUD_ENABLED = booleanPreferencesKey("ff_telemetry_hud_enabled")
    private val KEY_DRAG_ARC_ENABLED = booleanPreferencesKey("ff_drag_arc_enabled")
    private val KEY_DRAG_ARC_UNLOCKED = booleanPreferencesKey("ff_drag_arc_unlocked")
    private val KEY_DRAG_ARC_X = floatPreferencesKey("ff_drag_arc_x")
    private val KEY_DRAG_ARC_Y = floatPreferencesKey("ff_drag_arc_y")
    private val KEY_FOOTSTEP_FOCUS = booleanPreferencesKey("ff_footstep_focus")
    private val KEY_SAVED_PRE_DUCK_VOL = floatPreferencesKey("ff_saved_pre_duck_vol")
    private val KEY_PLAY_STYLE = stringPreferencesKey("ff_play_style")
    private val KEY_CLAW_MODE = stringPreferencesKey("ff_claw_mode")
    private val KEY_ACTIVE_RANGE = stringPreferencesKey("ff_active_range")
    private val KEY_TARGET_MOVEMENT = stringPreferencesKey("ff_target_movement")
    private val KEY_MATCH_TUNING_LEVEL = intPreferencesKey("ff_match_tuning_level")
    private val KEY_CUSTOM_FIRE_BTN_PCT = intPreferencesKey("ff_custom_fire_btn_pct")
    private val KEY_MATCH_ONLY_HUD = booleanPreferencesKey("ff_match_only_hud")
    private val KEY_AUTO_VISION_ON_FF = booleanPreferencesKey("ff_auto_vision_on_ff")
    private val KEY_PRO_DEFAULTS_V2 = booleanPreferencesKey("ff_pro_defaults_v2")
    private val KEY_COOLDOWN_HUD_ENABLED = booleanPreferencesKey("ff_cooldown_hud_enabled")
    private val KEY_COOLDOWN_PRESET_SEC = intPreferencesKey("ff_cooldown_preset_sec")
    private val KEY_COMBAT_CLEAN_MODE = booleanPreferencesKey("ff_combat_clean_mode")
    private val KEY_HAPTIC_LOCK_ENABLED = booleanPreferencesKey("ff_haptic_lock_enabled")
    private val KEY_AUTO_ADAPTIVE_TUNING = booleanPreferencesKey("ff_auto_adaptive_tuning")
    private val KEY_SIXTH_SENSE_FLANK = booleanPreferencesKey("ff_sixth_sense_flank")
    private val KEY_AUTO_FIRE_ALIGN_DONE = booleanPreferencesKey("ff_auto_fire_align_done")
    private val KEY_PRO_DEFAULTS_V3 = booleanPreferencesKey("ff_pro_defaults_v3")
    private val KEY_SENSITIVITY_JSON = stringPreferencesKey("ff_sensitivity_json")
    private val KEY_LAST_MATCH_REPORT_JSON = stringPreferencesKey("ff_last_match_report_json")

    fun observe(context: Context): Flow<FfPreferencesState> =
        context.applicationContext.ffMusicDataStore.data.map { prefs ->
            prefs.toFfPreferencesState()
        }

    suspend fun getSnapshot(context: Context): FfPreferencesState =
        observe(context).first()

    suspend fun ensureAutoProDefaultsIfNeeded(context: Context) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            if (prefs[KEY_PRO_DEFAULTS_V2] != true) {
                prefs[KEY_AUTO_START] = true
                prefs[KEY_CROSSHAIR_ENABLED] = true
                prefs[KEY_TELEMETRY_HUD_ENABLED] = true
                prefs[KEY_DRAG_ARC_ENABLED] = true
                prefs[KEY_FOOTSTEP_FOCUS] = true
                prefs[KEY_COOLDOWN_HUD_ENABLED] = true
                prefs[KEY_MATCH_ONLY_HUD] = true
                prefs[KEY_AUTO_VISION_ON_FF] = true
                prefs[KEY_PRO_DEFAULTS_V2] = true
            }
            if (prefs[KEY_PRO_DEFAULTS_V3] != true) {
                prefs[KEY_HAPTIC_LOCK_ENABLED] = true
                prefs[KEY_AUTO_ADAPTIVE_TUNING] = true
                prefs[KEY_SIXTH_SENSE_FLANK] = true
                prefs[KEY_PRO_DEFAULTS_V3] = true
            }
        }
    }

    suspend fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_ENABLED] = enabled
            if (enabled && prefs[KEY_PRO_DEFAULTS_V2] != true) {
                prefs[KEY_AUTO_START] = true
                prefs[KEY_CROSSHAIR_ENABLED] = true
                prefs[KEY_TELEMETRY_HUD_ENABLED] = true
                prefs[KEY_DRAG_ARC_ENABLED] = true
                prefs[KEY_FOOTSTEP_FOCUS] = true
                prefs[KEY_COOLDOWN_HUD_ENABLED] = true
                prefs[KEY_MATCH_ONLY_HUD] = true
                prefs[KEY_AUTO_VISION_ON_FF] = true
                prefs[KEY_PRO_DEFAULTS_V2] = true
            }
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

    suspend fun setMusicVolume(
        context: Context,
        volume: Float,
        keepFootstepAuto: Boolean = FfLiveVisionBus.state.value.isActive
    ) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            val clamped = volume.coerceIn(0f, 1f)
            prefs[KEY_MUSIC_VOLUME] = clamped
            if (clamped > 0.18f) {
                if (keepFootstepAuto && (prefs[KEY_FOOTSTEP_FOCUS] == true)) {
                    prefs[KEY_SAVED_PRE_DUCK_VOL] = clamped
                } else {
                    prefs[KEY_FOOTSTEP_FOCUS] = false
                }
            }
        }
    }

    suspend fun toggleFootstepFocus(
        context: Context,
        active: Boolean,
        smartAutoMode: Boolean = false
    ) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            val currentVol = (prefs[KEY_MUSIC_VOLUME] ?: 0.72f).coerceIn(0f, 1f)
            if (active) {
                val restoreBase = if (currentVol > 0.18f) currentVol else (prefs[KEY_SAVED_PRE_DUCK_VOL] ?: 0.72f)
                prefs[KEY_SAVED_PRE_DUCK_VOL] = restoreBase.coerceIn(0.25f, 1f)
                if (!smartAutoMode) {
                    prefs[KEY_MUSIC_VOLUME] = 0.12f
                }
                prefs[KEY_FOOTSTEP_FOCUS] = true
            } else {
                val restored = if (currentVol <= 0.18f) {
                    (prefs[KEY_SAVED_PRE_DUCK_VOL] ?: 0.72f).coerceIn(0.20f, 1f)
                } else {
                    currentVol
                }
                prefs[KEY_MUSIC_VOLUME] = restored
                prefs[KEY_FOOTSTEP_FOCUS] = false
            }
        }
    }

    suspend fun setCrosshairEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_CROSSHAIR_ENABLED] = enabled
        }
    }

    suspend fun setCrosshairStyle(context: Context, style: FfCrosshairStyle) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_CROSSHAIR_STYLE] = style.id
        }
    }

    suspend fun setCrosshairAccent(context: Context, accent: FfIconAccent) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_CROSSHAIR_ACCENT] = accent.id
        }
    }

    suspend fun setCrosshairSizeDp(context: Context, sizeDp: Int) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_CROSSHAIR_SIZE_DP] = sizeDp.coerceIn(12, 32)
        }
    }

    suspend fun setTelemetryHudEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_TELEMETRY_HUD_ENABLED] = enabled
        }
    }

    suspend fun setDragArcGuideEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_DRAG_ARC_ENABLED] = enabled
            if (!enabled) prefs[KEY_DRAG_ARC_UNLOCKED] = false
        }
    }

    suspend fun setDragArcUnlocked(context: Context, unlocked: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_DRAG_ARC_UNLOCKED] = unlocked
        }
    }

    suspend fun setDragArcPosition(context: Context, xFraction: Float, yFraction: Float) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_DRAG_ARC_X] = xFraction.coerceIn(0.05f, 0.95f)
            prefs[KEY_DRAG_ARC_Y] = yFraction.coerceIn(0.20f, 0.92f)
        }
    }

    suspend fun setPlayStyleAndClaw(context: Context, playStyle: FfPlayStyle, clawMode: FfClawMode) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_PLAY_STYLE] = playStyle.id
            prefs[KEY_CLAW_MODE] = clawMode.id
        }
    }

    suspend fun setActiveRange(context: Context, range: FfEngagementRange) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_ACTIVE_RANGE] = range.id
        }
    }

    suspend fun setTargetMovement(context: Context, movement: FfTargetMovement) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_TARGET_MOVEMENT] = movement.id
        }
    }

    suspend fun adjustMatchTuningLevel(context: Context, deltaStep: Int): Int {
        var resulting = 0
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            val current = (prefs[KEY_MATCH_TUNING_LEVEL] ?: 0).coerceIn(-5, 6)
            resulting = (current + deltaStep).coerceIn(-5, 6)
            prefs[KEY_MATCH_TUNING_LEVEL] = resulting
        }
        return resulting
    }

    suspend fun resetMatchTuningLevel(context: Context) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_MATCH_TUNING_LEVEL] = 0
        }
    }

    suspend fun setCustomFireButtonPct(context: Context, pctOrZeroAuto: Int) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_CUSTOM_FIRE_BTN_PCT] = if (pctOrZeroAuto <= 0) 0 else pctOrZeroAuto.coerceIn(36, 72)
        }
    }

    suspend fun setCooldownHudEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_COOLDOWN_HUD_ENABLED] = enabled
        }
    }

    suspend fun setCooldownPresetSec(context: Context, seconds: Int) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_COOLDOWN_PRESET_SEC] = seconds.coerceIn(10, 120)
        }
    }

    suspend fun setMatchOnlyHud(context: Context, matchOnly: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_MATCH_ONLY_HUD] = matchOnly
        }
    }

    suspend fun setAutoVisionOnFfLaunch(context: Context, autoVision: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_AUTO_VISION_ON_FF] = autoVision
        }
    }

    suspend fun saveSensitivityProfile(context: Context, profile: FfSensitivityProfile) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_PLAY_STYLE] = profile.playStyle.id
            prefs[KEY_CLAW_MODE] = profile.clawMode.id
            prefs[KEY_SENSITIVITY_JSON] = FfSensitivityCalculator.serializeProfile(profile)
        }
    }

    suspend fun setCombatCleanMode(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_COMBAT_CLEAN_MODE] = enabled
        }
    }

    suspend fun setHapticLockEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_HAPTIC_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setAutoAdaptiveTuning(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_AUTO_ADAPTIVE_TUNING] = enabled
        }
    }

    suspend fun setSixthSenseFlankEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_SIXTH_SENSE_FLANK] = enabled
        }
    }

    suspend fun setAutoFireAlignDone(context: Context, done: Boolean) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_AUTO_FIRE_ALIGN_DONE] = done
        }
    }

    suspend fun saveLastMatchReport(context: Context, report: FfMatchReport) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_LAST_MATCH_REPORT_JSON] = FfMatchReportAdvisor.serializeReport(report)
        }
    }

    suspend fun applySensitivityDeltaFromReport(
        context: Context,
        generalDelta: Int,
        markReportApplied: Boolean = true
    ): FfSensitivityProfile {
        val metrics = FfHardwareInspector.readHardwareMetrics(context)
        var updatedProfile: FfSensitivityProfile? = null
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            val currentState = prefs.toFfPreferencesState()
            val baseProfile = FfSensitivityCalculator.deserializeProfile(currentState.savedSensitivityJson)
                ?: FfSensitivityCalculator.calculateProfile(
                    metrics = metrics,
                    swipes = emptyList(),
                    playStyle = currentState.selectedPlayStyle,
                    clawMode = currentState.selectedClawMode,
                    activeRange = currentState.activeRange,
                    matchTuningLevel = currentState.matchTuningLevel,
                    customFireButtonPct = currentState.customFireButtonPct
                )
            val nextProfile = FfMatchReportAdvisor.applyDeltaToProfile(
                profile = baseProfile,
                generalDelta = generalDelta,
                metrics = metrics,
                activeRange = currentState.activeRange
            )
            prefs[KEY_SENSITIVITY_JSON] = FfSensitivityCalculator.serializeProfile(nextProfile)
            if (markReportApplied) {
                FfMatchReportAdvisor.deserializeReport(prefs[KEY_LAST_MATCH_REPORT_JSON])?.let { rep ->
                    val updatedRep = rep.copy(
                        currentGeneral = nextProfile.general,
                        currentRedDot = nextProfile.redDot,
                        currentScope2x = nextProfile.scope2x,
                        currentScope4x = nextProfile.scope4x,
                        currentSniperScope = nextProfile.sniperScope,
                        currentFreeLook = nextProfile.freeLook,
                        applied = true
                    )
                    prefs[KEY_LAST_MATCH_REPORT_JSON] = FfMatchReportAdvisor.serializeReport(updatedRep)
                }
            }
            updatedProfile = nextProfile
        }
        return updatedProfile ?: FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = FfPlayStyle.ALL_ROUNDER,
            clawMode = FfClawMode.TWO_THUMB
        )
    }

    suspend fun saveAutoLocatedFireButton(
        context: Context,
        xFraction: Float,
        yFraction: Float,
        pctSize: Int
    ) {
        context.applicationContext.ffMusicDataStore.edit { prefs ->
            prefs[KEY_DRAG_ARC_X] = xFraction.coerceIn(0.05f, 0.95f)
            prefs[KEY_DRAG_ARC_Y] = yFraction.coerceIn(0.20f, 0.92f)
            prefs[KEY_CUSTOM_FIRE_BTN_PCT] = pctSize.coerceIn(36, 72)
            prefs[KEY_DRAG_ARC_UNLOCKED] = false
            prefs[KEY_AUTO_FIRE_ALIGN_DONE] = true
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
        autoStartOnFfLaunch = this[KEY_AUTO_START] ?: true,
        authorizedManifestUrl = this[KEY_MANIFEST_URL].orEmpty(),
        trackOverrides = FfAudioMatcher.deserializeOverrides(this[KEY_TRACK_OVERRIDES]),
        crosshairEnabled = this[KEY_CROSSHAIR_ENABLED] ?: true,
        crosshairStyle = FfCrosshairStyle.fromId(this[KEY_CROSSHAIR_STYLE]),
        crosshairAccent = FfIconAccent.fromId(this[KEY_CROSSHAIR_ACCENT] ?: FfIconAccent.NEON_CYAN.id),
        crosshairSizeDp = (this[KEY_CROSSHAIR_SIZE_DP] ?: 18).coerceIn(12, 32),
        telemetryHudEnabled = this[KEY_TELEMETRY_HUD_ENABLED] ?: true,
        dragArcGuideEnabled = this[KEY_DRAG_ARC_ENABLED] ?: true,
        dragArcUnlocked = this[KEY_DRAG_ARC_UNLOCKED] ?: false,
        dragArcXFraction = (this[KEY_DRAG_ARC_X] ?: 0.84f).coerceIn(0.05f, 0.95f),
        dragArcYFraction = (this[KEY_DRAG_ARC_Y] ?: 0.74f).coerceIn(0.20f, 0.92f),
        footstepFocusActive = this[KEY_FOOTSTEP_FOCUS] ?: true,
        savedPreDuckVolume = (this[KEY_SAVED_PRE_DUCK_VOL] ?: 0.72f).coerceIn(0.20f, 1f),
        matchOnlyHud = this[KEY_MATCH_ONLY_HUD] ?: true,
        autoVisionOnFfLaunch = this[KEY_AUTO_VISION_ON_FF] ?: true,
        selectedPlayStyle = FfPlayStyle.fromId(this[KEY_PLAY_STYLE]),
        selectedClawMode = FfClawMode.fromId(this[KEY_CLAW_MODE]),
        activeRange = FfEngagementRange.fromId(this[KEY_ACTIVE_RANGE]),
        targetMovement = FfTargetMovement.fromId(this[KEY_TARGET_MOVEMENT]),
        matchTuningLevel = (this[KEY_MATCH_TUNING_LEVEL] ?: 0).coerceIn(-5, 6),
        customFireButtonPct = (this[KEY_CUSTOM_FIRE_BTN_PCT] ?: 0).let { if (it <= 0) 0 else it.coerceIn(36, 72) },
        cooldownHudEnabled = this[KEY_COOLDOWN_HUD_ENABLED] ?: true,
        cooldownPresetSec = (this[KEY_COOLDOWN_PRESET_SEC] ?: 45).coerceIn(10, 120),
        combatCleanMode = this[KEY_COMBAT_CLEAN_MODE] ?: true,
        hapticLockEnabled = this[KEY_HAPTIC_LOCK_ENABLED] ?: true,
        autoAdaptiveTuning = this[KEY_AUTO_ADAPTIVE_TUNING] ?: true,
        sixthSenseFlankEnabled = this[KEY_SIXTH_SENSE_FLANK] ?: true,
        autoFireAlignDone = this[KEY_AUTO_FIRE_ALIGN_DONE] ?: false,
        savedSensitivityJson = this[KEY_SENSITIVITY_JSON].orEmpty(),
        lastMatchReportJson = this[KEY_LAST_MATCH_REPORT_JSON].orEmpty()
    )
}
