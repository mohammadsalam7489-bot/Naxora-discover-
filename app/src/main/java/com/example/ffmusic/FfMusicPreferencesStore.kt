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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

private val Context.castSensitivityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "naxora_ff_music_prefs"
)

/**
 * Lightweight Jetpack DataStore repository for Cast Sensitivity Coach preferences,
 * thumb calibration swipes, and analyzed session sensitivity profiles.
 * Automatically purges legacy FF-Music Room DB and hack-HUD preference keys on startup.
 */
object FfMusicPreferencesStore {
    private val KEY_AUTO_PROMPT_FF = booleanPreferencesKey("cast_auto_prompt_on_ff")
    private val KEY_PLAY_STYLE = stringPreferencesKey("ff_play_style")
    private val KEY_CLAW_MODE = stringPreferencesKey("ff_claw_mode")
    private val KEY_ACTIVE_RANGE = stringPreferencesKey("ff_active_range")
    private val KEY_CUSTOM_FIRE_BTN_PCT = intPreferencesKey("ff_custom_fire_btn_pct")
    private val KEY_SHOW_FLOATING_PILL = booleanPreferencesKey("cast_show_floating_pill")
    private val KEY_PILL_POS_X = floatPreferencesKey("cast_pill_pos_x")
    private val KEY_PILL_POS_Y = floatPreferencesKey("cast_pill_pos_y")
    private val KEY_SAVED_SWIPES_JSON = stringPreferencesKey("cast_saved_swipes_json")
    private val KEY_SENSITIVITY_JSON = stringPreferencesKey("ff_sensitivity_json")
    private val KEY_LAST_MATCH_REPORT_JSON = stringPreferencesKey("ff_last_match_report_json")
    private val KEY_CURRENT_FF_SENS_JSON = stringPreferencesKey("ff_current_sens_baseline_json")
    private val KEY_USE_CURRENT_BASELINE = booleanPreferencesKey("ff_use_current_baseline")
    private val KEY_NEXT_CAST_VERIFY = booleanPreferencesKey("ff_next_cast_verify_round")
    private val KEY_BASELINE_REPORT_JSON = stringPreferencesKey("ff_baseline_report_json")
    private val KEY_VERIFY_COMPARISON_JSON = stringPreferencesKey("ff_verify_comparison_json")
    private val KEY_STORAGE_PURGED_V4 = booleanPreferencesKey("cast_legacy_storage_purged_v4")

    private val LEGACY_KEYS_TO_REMOVE: List<Preferences.Key<*>> = listOf(
        booleanPreferencesKey("ff_mode_enabled"),
        stringPreferencesKey("ff_icon_size"),
        stringPreferencesKey("ff_icon_accent"),
        floatPreferencesKey("ff_icon_opacity"),
        floatPreferencesKey("ff_icon_pos_x"),
        floatPreferencesKey("ff_icon_pos_y"),
        booleanPreferencesKey("ff_icon_hidden"),
        floatPreferencesKey("ff_music_volume"),
        booleanPreferencesKey("ff_shuffle_enabled"),
        booleanPreferencesKey("ff_repeat_enabled"),
        booleanPreferencesKey("ff_auto_start_on_launch"),
        stringPreferencesKey("ff_authorized_manifest_url"),
        stringPreferencesKey("ff_track_overrides_json"),
        booleanPreferencesKey("ff_crosshair_enabled"),
        stringPreferencesKey("ff_crosshair_style"),
        stringPreferencesKey("ff_crosshair_accent"),
        intPreferencesKey("ff_crosshair_size_dp"),
        booleanPreferencesKey("ff_telemetry_hud_enabled"),
        booleanPreferencesKey("ff_drag_arc_enabled"),
        booleanPreferencesKey("ff_drag_arc_unlocked"),
        floatPreferencesKey("ff_drag_arc_x"),
        floatPreferencesKey("ff_drag_arc_y"),
        booleanPreferencesKey("ff_footstep_focus"),
        floatPreferencesKey("ff_saved_pre_duck_vol"),
        stringPreferencesKey("ff_target_movement"),
        intPreferencesKey("ff_match_tuning_level"),
        booleanPreferencesKey("ff_match_only_hud"),
        booleanPreferencesKey("ff_auto_vision_on_ff"),
        booleanPreferencesKey("ff_pro_defaults_v2"),
        booleanPreferencesKey("ff_cooldown_hud_enabled"),
        intPreferencesKey("ff_cooldown_preset_sec"),
        booleanPreferencesKey("ff_combat_clean_mode"),
        booleanPreferencesKey("ff_haptic_lock_enabled"),
        booleanPreferencesKey("ff_auto_adaptive_tuning"),
        booleanPreferencesKey("ff_sixth_sense_flank"),
        booleanPreferencesKey("ff_auto_fire_align_done"),
        booleanPreferencesKey("ff_pro_defaults_v3")
    )

    fun observe(context: Context): Flow<FfPreferencesState> =
        context.applicationContext.castSensitivityDataStore.data.map { prefs ->
            prefs.toFfPreferencesState()
        }

    suspend fun getSnapshot(context: Context): FfPreferencesState =
        observe(context).first()

    /**
     * Deletes legacy FF Music Room database files (`naxora_ff_music_db*`) and strips all
     * deprecated FF-Music / hack-overlay preference keys so zero wasted storage remains.
     */
    suspend fun purgeLegacyMusicAndHackStorage(context: Context) {
        val appCtx = context.applicationContext
        withContext(Dispatchers.IO) {
            runCatching { appCtx.deleteDatabase("naxora_ff_music_db") }
            runCatching {
                val dbFile = appCtx.getDatabasePath("naxora_ff_music_db")
                listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
                    val target = File(dbFile.absolutePath + suffix)
                    if (target.exists()) target.delete()
                }
            }
            appCtx.castSensitivityDataStore.edit { prefs ->
                if (prefs[KEY_STORAGE_PURGED_V4] != true) {
                    LEGACY_KEYS_TO_REMOVE.forEach { key -> prefs.remove(key) }
                    prefs[KEY_STORAGE_PURGED_V4] = true
                }
            }
        }
    }

    suspend fun setAutoPromptOnFfLaunch(context: Context, enabled: Boolean) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_AUTO_PROMPT_FF] = enabled
        }
    }

    suspend fun setPlayStyleAndClaw(context: Context, playStyle: FfPlayStyle, clawMode: FfClawMode) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_PLAY_STYLE] = playStyle.id
            prefs[KEY_CLAW_MODE] = clawMode.id
        }
    }

    suspend fun setActiveRange(context: Context, range: FfEngagementRange) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_ACTIVE_RANGE] = range.id
        }
    }

    suspend fun setCustomFireButtonPct(context: Context, pctOrZeroAuto: Int) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_CUSTOM_FIRE_BTN_PCT] = if (pctOrZeroAuto <= 0) 0 else pctOrZeroAuto.coerceIn(36, 72)
        }
    }

    suspend fun setShowFloatingPill(context: Context, show: Boolean) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_SHOW_FLOATING_PILL] = show
        }
    }

    suspend fun setPillPosition(context: Context, xFraction: Float, yFraction: Float) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_PILL_POS_X] = xFraction.coerceIn(0f, 1f)
            prefs[KEY_PILL_POS_Y] = yFraction.coerceIn(0.02f, 0.90f)
        }
    }

    suspend fun saveSwipes(context: Context, swipes: List<FfSwipeSample>) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_SAVED_SWIPES_JSON] = FfSensitivityCalculator.serializeSwipes(swipes)
        }
    }

    suspend fun saveSensitivityProfile(context: Context, profile: FfSensitivityProfile) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_PLAY_STYLE] = profile.playStyle.id
            prefs[KEY_CLAW_MODE] = profile.clawMode.id
            prefs[KEY_SENSITIVITY_JSON] = FfSensitivityCalculator.serializeProfile(profile)
        }
    }

    suspend fun saveLastMatchReport(context: Context, report: FfMatchReport) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_LAST_MATCH_REPORT_JSON] = FfMatchReportAdvisor.serializeReport(report)
        }
    }

    suspend fun saveCurrentFfBaseline(context: Context, baseline: FfCurrentFfBaseline, enableImmediately: Boolean = true) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_CURRENT_FF_SENS_JSON] = FfVerifyEngine.serializeCurrentBaseline(baseline)
            if (enableImmediately) {
                prefs[KEY_USE_CURRENT_BASELINE] = true
            }
        }
    }

    suspend fun setUseCurrentFfBaseline(context: Context, enabled: Boolean) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_USE_CURRENT_BASELINE] = enabled
        }
    }

    suspend fun setNextCastIsVerifyRound(context: Context, isVerify: Boolean) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_NEXT_CAST_VERIFY] = isVerify
        }
    }

    suspend fun saveBaselineReport(context: Context, report: FfMatchReport) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_BASELINE_REPORT_JSON] = FfMatchReportAdvisor.serializeReport(report)
        }
    }

    suspend fun saveVerifyComparison(context: Context, comparison: FfVerifyComparison) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs[KEY_VERIFY_COMPARISON_JSON] = FfVerifyEngine.serializeComparison(comparison)
            prefs[KEY_NEXT_CAST_VERIFY] = false
        }
    }

    suspend fun clearVerifyHistory(context: Context) {
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            prefs.remove(KEY_BASELINE_REPORT_JSON)
            prefs.remove(KEY_VERIFY_COMPARISON_JSON)
            prefs[KEY_NEXT_CAST_VERIFY] = false
        }
    }

    suspend fun saveMissionConfirmedResult(
        context: Context,
        report: FfMatchReport
    ): FfSensitivityProfile {
        val metrics = FfHardwareInspector.readHardwareMetrics(context)
        var savedProfile: FfSensitivityProfile? = null
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            val currentState = prefs.toFfPreferencesState()
            val swipes = FfSensitivityCalculator.deserializeSwipes(currentState.savedSwipesJson)
            val baseProfile = FfSensitivityCalculator.deserializeProfile(currentState.savedSensitivityJson)
                ?: FfSensitivityCalculator.calculateProfile(
                    metrics = metrics,
                    swipes = swipes,
                    playStyle = currentState.selectedPlayStyle,
                    clawMode = currentState.selectedClawMode,
                    activeRange = currentState.activeRange,
                    customFireButtonPct = currentState.customFireButtonPct
                )
            val nextProfile = FfMatchReportAdvisor.applySuggestedReportToProfile(
                profile = baseProfile,
                report = report,
                metrics = metrics,
                activeRange = currentState.activeRange
            )
            val confirmedReport = report.copy(
                currentGeneral = nextProfile.general,
                currentRedDot = nextProfile.redDot,
                currentScope2x = nextProfile.scope2x,
                currentScope4x = nextProfile.scope4x,
                currentSniperScope = nextProfile.sniperScope,
                currentFreeLook = nextProfile.freeLook,
                suggestedGeneral = nextProfile.general,
                suggestedRedDot = nextProfile.redDot,
                suggestedScope2x = nextProfile.scope2x,
                suggestedScope4x = nextProfile.scope4x,
                suggestedSniperScope = nextProfile.sniperScope,
                suggestedFreeLook = nextProfile.freeLook,
                applied = true
            )
            prefs[KEY_PLAY_STYLE] = nextProfile.playStyle.id
            prefs[KEY_SENSITIVITY_JSON] = FfSensitivityCalculator.serializeProfile(nextProfile)
            prefs[KEY_LAST_MATCH_REPORT_JSON] = FfMatchReportAdvisor.serializeReport(confirmedReport)
            savedProfile = nextProfile
        }
        return savedProfile ?: FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = FfPlayStyle.ALL_ROUNDER,
            clawMode = FfClawMode.TWO_THUMB
        )
    }

    suspend fun applyReportRecommendations(context: Context): FfSensitivityProfile {
        val metrics = FfHardwareInspector.readHardwareMetrics(context)
        var resultingProfile: FfSensitivityProfile? = null
        context.applicationContext.castSensitivityDataStore.edit { prefs ->
            val currentState = prefs.toFfPreferencesState()
            val swipes = FfSensitivityCalculator.deserializeSwipes(currentState.savedSwipesJson)
            val currentReport = FfMatchReportAdvisor.deserializeReport(prefs[KEY_LAST_MATCH_REPORT_JSON])
            val baseProfile = FfSensitivityCalculator.deserializeProfile(currentState.savedSensitivityJson)
                ?: FfSensitivityCalculator.calculateProfile(
                    metrics = metrics,
                    swipes = swipes,
                    playStyle = currentState.selectedPlayStyle,
                    clawMode = currentState.selectedClawMode,
                    activeRange = currentState.activeRange,
                    customFireButtonPct = currentState.customFireButtonPct
                )

            val nextProfile = if (currentReport != null) {
                FfMatchReportAdvisor.applySuggestedReportToProfile(
                    profile = baseProfile,
                    report = currentReport,
                    metrics = metrics,
                    activeRange = currentState.activeRange
                )
            } else {
                baseProfile
            }

            prefs[KEY_PLAY_STYLE] = nextProfile.playStyle.id
            prefs[KEY_SENSITIVITY_JSON] = FfSensitivityCalculator.serializeProfile(nextProfile)

            if (currentReport != null) {
                val updatedRep = currentReport.copy(
                    currentGeneral = nextProfile.general,
                    currentRedDot = nextProfile.redDot,
                    currentScope2x = nextProfile.scope2x,
                    currentScope4x = nextProfile.scope4x,
                    currentSniperScope = nextProfile.sniperScope,
                    currentFreeLook = nextProfile.freeLook,
                    suggestedGeneral = nextProfile.general,
                    suggestedRedDot = nextProfile.redDot,
                    suggestedScope2x = nextProfile.scope2x,
                    suggestedScope4x = nextProfile.scope4x,
                    suggestedSniperScope = nextProfile.sniperScope,
                    suggestedFreeLook = nextProfile.freeLook,
                    applied = true
                )
                prefs[KEY_LAST_MATCH_REPORT_JSON] = FfMatchReportAdvisor.serializeReport(updatedRep)
            }
            resultingProfile = nextProfile
        }
        return resultingProfile ?: FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = FfPlayStyle.ALL_ROUNDER,
            clawMode = FfClawMode.TWO_THUMB
        )
    }

    private fun Preferences.toFfPreferencesState(): FfPreferencesState = FfPreferencesState(
        autoPromptOnFfLaunch = this[KEY_AUTO_PROMPT_FF] ?: false,
        selectedPlayStyle = FfPlayStyle.fromId(this[KEY_PLAY_STYLE]),
        selectedClawMode = FfClawMode.fromId(this[KEY_CLAW_MODE]),
        activeRange = FfEngagementRange.fromId(this[KEY_ACTIVE_RANGE]),
        customFireButtonPct = (this[KEY_CUSTOM_FIRE_BTN_PCT] ?: 0).let { if (it <= 0) 0 else it.coerceIn(36, 72) },
        showFloatingPill = this[KEY_SHOW_FLOATING_PILL] ?: true,
        pillPosXFraction = (this[KEY_PILL_POS_X] ?: 0.50f).coerceIn(0f, 1f),
        pillPosYFraction = (this[KEY_PILL_POS_Y] ?: 0.06f).coerceIn(0.02f, 0.90f),
        savedSwipesJson = this[KEY_SAVED_SWIPES_JSON].orEmpty(),
        savedSensitivityJson = this[KEY_SENSITIVITY_JSON].orEmpty(),
        lastMatchReportJson = this[KEY_LAST_MATCH_REPORT_JSON].orEmpty(),
        currentFfSensJson = this[KEY_CURRENT_FF_SENS_JSON].orEmpty(),
        useCurrentFfBaseline = this[KEY_USE_CURRENT_BASELINE] ?: false,
        nextCastIsVerifyRound = this[KEY_NEXT_CAST_VERIFY] ?: false,
        baselineReportJson = this[KEY_BASELINE_REPORT_JSON].orEmpty(),
        verifyComparisonJson = this[KEY_VERIFY_COMPARISON_JSON].orEmpty()
    )
}
