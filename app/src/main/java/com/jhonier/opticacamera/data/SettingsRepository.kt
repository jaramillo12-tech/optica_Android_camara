package com.jhonier.opticacamera.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jhonier.opticacamera.model.AspectRatioMode
import com.jhonier.opticacamera.model.BuiltInFilters
import com.jhonier.opticacamera.model.CaptureSpeedMode
import com.jhonier.opticacamera.model.FilterConfig
import com.jhonier.opticacamera.model.GridOverlayMode
import com.jhonier.opticacamera.model.MotionPhotoMode
import com.jhonier.opticacamera.model.SensorProcessingMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.opticaDataStore: DataStore<Preferences> by preferencesDataStore(name = "optica_prefs")

data class UserCameraPreferences(
    val processingMode: SensorProcessingMode = SensorProcessingMode.ORIGINAL_ISP,
    val motionPhotoMode: MotionPhotoMode = MotionPhotoMode.AUTO,
    val keepOriginalCopy: Boolean = true,
    val gridMode: GridOverlayMode = GridOverlayMode.RULE_OF_THIRDS,
    val showLevelIndicator: Boolean = true,
    val shutterSoundEnabled: Boolean = true,
    val aspectRatio: AspectRatioMode = AspectRatioMode.RATIO_4_3,
    val saveMirrored: Boolean = true,
    val selfieSmoothing: Boolean = false,
    val flashRecovery: Boolean = true,
    val captureSpeedMode: CaptureSpeedMode = CaptureSpeedMode.FAST,
    val activeFilterId: String = BuiltInFilters.ORIGINAL.id,
    val customFilters: List<FilterConfig> = emptyList(),
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val PROCESSING_MODE = stringPreferencesKey("processing_mode")
        val MOTION_PHOTO_MODE = stringPreferencesKey("motion_photo_mode")
        val KEEP_ORIGINAL_COPY = booleanPreferencesKey("keep_original_copy")
        val GRID_MODE = stringPreferencesKey("grid_mode")
        val SHOW_LEVEL = booleanPreferencesKey("show_level")
        val SHUTTER_SOUND = booleanPreferencesKey("shutter_sound")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val SAVE_MIRRORED = booleanPreferencesKey("save_mirrored")
        val SELFIE_SMOOTHING = booleanPreferencesKey("selfie_smoothing")
        val FLASH_RECOVERY = booleanPreferencesKey("flash_recovery")
        val CAPTURE_SPEED_MODE = stringPreferencesKey("capture_speed_mode")
        val ACTIVE_FILTER_ID = stringPreferencesKey("active_filter_id")
        val CUSTOM_FILTERS_JSON = stringPreferencesKey("custom_filters_json")
    }

    val preferencesFlow: Flow<UserCameraPreferences> = context.opticaDataStore.data.map { prefs ->
        UserCameraPreferences(
            processingMode = prefs[Keys.PROCESSING_MODE]?.let { name ->
                SensorProcessingMode.entries.firstOrNull { it.name == name }
            } ?: SensorProcessingMode.ORIGINAL_ISP,
            motionPhotoMode = prefs[Keys.MOTION_PHOTO_MODE]?.let { name ->
                MotionPhotoMode.entries.firstOrNull { it.name == name }
            } ?: MotionPhotoMode.AUTO,
            keepOriginalCopy = prefs[Keys.KEEP_ORIGINAL_COPY] ?: true,
            gridMode = prefs[Keys.GRID_MODE]?.let { name ->
                GridOverlayMode.entries.firstOrNull { it.name == name }
            } ?: GridOverlayMode.RULE_OF_THIRDS,
            showLevelIndicator = prefs[Keys.SHOW_LEVEL] ?: true,
            shutterSoundEnabled = prefs[Keys.SHUTTER_SOUND] ?: true,
            aspectRatio = prefs[Keys.ASPECT_RATIO]?.let { name ->
                AspectRatioMode.entries.firstOrNull { it.name == name }
            } ?: AspectRatioMode.RATIO_4_3,
            saveMirrored = prefs[Keys.SAVE_MIRRORED] ?: true,
            selfieSmoothing = prefs[Keys.SELFIE_SMOOTHING] ?: false,
            flashRecovery = prefs[Keys.FLASH_RECOVERY] ?: true,
            captureSpeedMode = prefs[Keys.CAPTURE_SPEED_MODE]?.let { name ->
                CaptureSpeedMode.entries.firstOrNull { it.name == name }
            } ?: CaptureSpeedMode.FAST,
            activeFilterId = prefs[Keys.ACTIVE_FILTER_ID] ?: BuiltInFilters.ORIGINAL.id,
            customFilters = decodeCustomFilters(prefs[Keys.CUSTOM_FILTERS_JSON]),
        )
    }

    suspend fun setProcessingMode(mode: SensorProcessingMode) {
        context.opticaDataStore.edit { it[Keys.PROCESSING_MODE] = mode.name }
    }

    suspend fun setMotionPhotoMode(mode: MotionPhotoMode) {
        context.opticaDataStore.edit { it[Keys.MOTION_PHOTO_MODE] = mode.name }
    }

    suspend fun setKeepOriginalCopy(keep: Boolean) {
        context.opticaDataStore.edit { it[Keys.KEEP_ORIGINAL_COPY] = keep }
    }

    suspend fun setGridMode(mode: GridOverlayMode) {
        context.opticaDataStore.edit { it[Keys.GRID_MODE] = mode.name }
    }

    suspend fun setShowLevelIndicator(show: Boolean) {
        context.opticaDataStore.edit { it[Keys.SHOW_LEVEL] = show }
    }

    suspend fun setShutterSoundEnabled(enabled: Boolean) {
        context.opticaDataStore.edit { it[Keys.SHUTTER_SOUND] = enabled }
    }

    suspend fun setAspectRatio(ratio: AspectRatioMode) {
        context.opticaDataStore.edit { it[Keys.ASPECT_RATIO] = ratio.name }
    }

    suspend fun setSaveMirrored(save: Boolean) {
        context.opticaDataStore.edit { it[Keys.SAVE_MIRRORED] = save }
    }

    suspend fun setSelfieSmoothing(enabled: Boolean) {
        context.opticaDataStore.edit { it[Keys.SELFIE_SMOOTHING] = enabled }
    }

    suspend fun setFlashRecovery(enabled: Boolean) {
        context.opticaDataStore.edit { it[Keys.FLASH_RECOVERY] = enabled }
    }

    suspend fun setCaptureSpeedMode(mode: CaptureSpeedMode) {
        context.opticaDataStore.edit { it[Keys.CAPTURE_SPEED_MODE] = mode.name }
    }

    suspend fun setActiveFilterId(filterId: String) {
        context.opticaDataStore.edit { it[Keys.ACTIVE_FILTER_ID] = filterId }
    }

    suspend fun saveCustomFilter(filter: FilterConfig) {
        context.opticaDataStore.edit { prefs ->
            val current = decodeCustomFilters(prefs[Keys.CUSTOM_FILTERS_JSON]).toMutableList()
            val existingIdx = current.indexOfFirst { it.id == filter.id }
            val normalized = filter.copy(isCustom = true)
            if (existingIdx >= 0) {
                current[existingIdx] = normalized
            } else {
                current.add(0, normalized)
            }
            prefs[Keys.CUSTOM_FILTERS_JSON] = encodeCustomFilters(current)
            prefs[Keys.ACTIVE_FILTER_ID] = normalized.id
        }
    }

    suspend fun deleteCustomFilter(filterId: String) {
        context.opticaDataStore.edit { prefs ->
            val current = decodeCustomFilters(prefs[Keys.CUSTOM_FILTERS_JSON])
                .filterNot { it.id == filterId }
            prefs[Keys.CUSTOM_FILTERS_JSON] = encodeCustomFilters(current)
            if (prefs[Keys.ACTIVE_FILTER_ID] == filterId) {
                prefs[Keys.ACTIVE_FILTER_ID] = BuiltInFilters.ORIGINAL.id
            }
        }
    }

    private fun encodeCustomFilters(list: List<FilterConfig>): String {
        val arr = JSONArray()
        list.forEach { f ->
            val obj = JSONObject().apply {
                put("id", f.id)
                put("name", f.name)
                put("brightness", f.brightness.toDouble())
                put("contrast", f.contrast.toDouble())
                put("saturation", f.saturation.toDouble())
                put("temperature", f.temperature.toDouble())
                put("tint", f.tint.toDouble())
                put("fade", f.fade.toDouble())
                put("vignette", f.vignette.toDouble())
                put("grain", f.grain.toDouble())
                put("sepia", f.sepia.toDouble())
                put("swatchHex", f.swatchHex)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun decodeCustomFilters(raw: String?): List<FilterConfig> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        FilterConfig(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            isCustom = true,
                            brightness = obj.optDouble("brightness", 0.0).toFloat(),
                            contrast = obj.optDouble("contrast", 1.0).toFloat(),
                            saturation = obj.optDouble("saturation", 1.0).toFloat(),
                            temperature = obj.optDouble("temperature", 0.0).toFloat(),
                            tint = obj.optDouble("tint", 0.0).toFloat(),
                            fade = obj.optDouble("fade", 0.0).toFloat(),
                            vignette = obj.optDouble("vignette", 0.0).toFloat(),
                            grain = obj.optDouble("grain", 0.0).toFloat(),
                            sepia = obj.optDouble("sepia", 0.0).toFloat(),
                            swatchHex = obj.optLong("swatchHex", 0xFFF5B731L),
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
