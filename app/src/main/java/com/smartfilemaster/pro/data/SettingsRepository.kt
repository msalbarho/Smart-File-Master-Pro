package com.smartfilemaster.pro.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.smartfilemaster.pro.model.AppSettings
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.ExplorerPreferences
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.PaneViewMode
import com.smartfilemaster.pro.model.SortField
import com.smartfilemaster.pro.model.SortOrder
import com.smartfilemaster.pro.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap

private val dataStoresByPath = ConcurrentHashMap<String, DataStore<Preferences>>()

private fun obtainDataStore(context: Context): DataStore<Preferences> {
    val appContext = context.applicationContext ?: context
    val file = appContext.preferencesDataStoreFile("smart_file_master_prefs")
    val key = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
    return dataStoresByPath.computeIfAbsent(key) {
        PreferenceDataStoreFactory.create(produceFile = { file })
    }
}

class SettingsRepository(private val context: Context) {

    private val dataStore: DataStore<Preferences> = obtainDataStore(context)

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden_files")
        val CONFIRM_DELETE = booleanPreferencesKey("confirm_before_delete")
        val START_DUAL_PANE = booleanPreferencesKey("start_in_dual_pane")
        val SORT_FIELD = stringPreferencesKey("sort_field")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val FAVORITE_PATHS = stringSetPreferencesKey("favorite_paths")

        // Phase 02 Explorer State Persistence
        val PANE_A_PATH = stringPreferencesKey("pane_a_path")
        val PANE_B_PATH = stringPreferencesKey("pane_b_path")
        val ACTIVE_PANE_ID = stringPreferencesKey("active_pane_id")
        val DISPLAY_MODE = stringPreferencesKey("explorer_display_mode")
        val PANE_ORDER = stringPreferencesKey("explorer_pane_order")
        val MAXIMIZED_PANE_ID = stringPreferencesKey("explorer_maximized_pane_id")
        val PANE_A_SORT_FIELD = stringPreferencesKey("pane_a_sort_field")
        val PANE_A_SORT_ORDER = stringPreferencesKey("pane_a_sort_order")
        val PANE_B_SORT_FIELD = stringPreferencesKey("pane_b_sort_field")
        val PANE_B_SORT_ORDER = stringPreferencesKey("pane_b_sort_order")
        val PANE_A_VIEW_MODE = stringPreferencesKey("pane_a_view_mode")
        val PANE_B_VIEW_MODE = stringPreferencesKey("pane_b_view_mode")
        val SPLIT_FRACTION = floatPreferencesKey("explorer_split_fraction")

        // Phase 02.1 Dynamic Sky Preferences
        val DYNAMIC_SKY_ENABLED = booleanPreferencesKey("dynamic_sky_enabled")
        val SKY_ANIMATION_ENABLED = booleanPreferencesKey("sky_animation_enabled")
        val SKY_INTENSITY = floatPreferencesKey("sky_intensity")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN] ?: false,
            confirmBeforeDelete = prefs[Keys.CONFIRM_DELETE] ?: true,
            startInDualPane = prefs[Keys.START_DUAL_PANE] ?: true,
            sortField = prefs[Keys.SORT_FIELD]?.let { runCatching { SortField.valueOf(it) }.getOrNull() }
                ?: SortField.NAME,
            sortOrder = prefs[Keys.SORT_ORDER]?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() }
                ?: SortOrder.ASC,
            dynamicSkyEnabled = prefs[Keys.DYNAMIC_SKY_ENABLED] ?: true,
            skyAnimationEnabled = prefs[Keys.SKY_ANIMATION_ENABLED] ?: true,
            skyIntensity = AppSettings.clampSkyIntensity(prefs[Keys.SKY_INTENSITY] ?: AppSettings.DEFAULT_SKY_INTENSITY),
        )
    }

    val explorerPrefsFlow: Flow<ExplorerPreferences> = dataStore.data.map { prefs ->
        val defaultSortField = prefs[Keys.SORT_FIELD]?.let { runCatching { SortField.valueOf(it) }.getOrNull() }
            ?: SortField.NAME
        val defaultSortOrder = prefs[Keys.SORT_ORDER]?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() }
            ?: SortOrder.ASC
        val startDual = prefs[Keys.START_DUAL_PANE] ?: true
        val defaultDisplay = if (startDual) ExplorerDisplayMode.DUAL_PANE else ExplorerDisplayMode.SINGLE_PANE

        ExplorerPreferences(
            paneAPath = prefs[Keys.PANE_A_PATH] ?: "",
            paneBPath = prefs[Keys.PANE_B_PATH] ?: "",
            activePaneId = prefs[Keys.ACTIVE_PANE_ID]?.let { runCatching { PaneId.valueOf(it) }.getOrNull() }
                ?: PaneId.A,
            displayMode = prefs[Keys.DISPLAY_MODE]?.let { runCatching { ExplorerDisplayMode.valueOf(it) }.getOrNull() }
                ?: defaultDisplay,
            paneOrder = prefs[Keys.PANE_ORDER]?.let { runCatching { PaneOrder.valueOf(it) }.getOrNull() }
                ?: PaneOrder.A_FIRST,
            maximizedPaneId = prefs[Keys.MAXIMIZED_PANE_ID]?.takeIf { it.isNotEmpty() }
                ?.let { runCatching { PaneId.valueOf(it) }.getOrNull() },
            paneASortField = prefs[Keys.PANE_A_SORT_FIELD]?.let { runCatching { SortField.valueOf(it) }.getOrNull() }
                ?: defaultSortField,
            paneASortOrder = prefs[Keys.PANE_A_SORT_ORDER]?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() }
                ?: defaultSortOrder,
            paneBSortField = prefs[Keys.PANE_B_SORT_FIELD]?.let { runCatching { SortField.valueOf(it) }.getOrNull() }
                ?: defaultSortField,
            paneBSortOrder = prefs[Keys.PANE_B_SORT_ORDER]?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() }
                ?: defaultSortOrder,
            paneAViewMode = prefs[Keys.PANE_A_VIEW_MODE]?.let { runCatching { PaneViewMode.valueOf(it) }.getOrNull() }
                ?: PaneViewMode.LIST,
            paneBViewMode = prefs[Keys.PANE_B_VIEW_MODE]?.let { runCatching { PaneViewMode.valueOf(it) }.getOrNull() }
                ?: PaneViewMode.COMPACT,
            splitFraction = (prefs[Keys.SPLIT_FRACTION] ?: 0.5f).coerceIn(0.28f, 0.72f),
        )
    }

    val favoritesFlow: Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs[Keys.FAVORITE_PATHS] ?: emptySet()
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicSkyEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC_SKY_ENABLED] = enabled }
    }

    suspend fun setSkyAnimationEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SKY_ANIMATION_ENABLED] = enabled }
    }

    suspend fun setSkyIntensity(intensity: Float) {
        val clamped = AppSettings.clampSkyIntensity(intensity)
        dataStore.edit { it[Keys.SKY_INTENSITY] = clamped }
    }

    suspend fun setShowHiddenFiles(show: Boolean) {
        dataStore.edit { it[Keys.SHOW_HIDDEN] = show }
    }

    suspend fun setConfirmBeforeDelete(confirm: Boolean) {
        dataStore.edit { it[Keys.CONFIRM_DELETE] = confirm }
    }

    suspend fun setStartInDualPane(enabled: Boolean) {
        dataStore.edit {
            it[Keys.START_DUAL_PANE] = enabled
            it[Keys.DISPLAY_MODE] = if (enabled) ExplorerDisplayMode.DUAL_PANE.name else ExplorerDisplayMode.SINGLE_PANE.name
        }
    }

    suspend fun setSort(field: SortField, order: SortOrder) {
        dataStore.edit {
            it[Keys.SORT_FIELD] = field.name
            it[Keys.SORT_ORDER] = order.name
            it[Keys.PANE_A_SORT_FIELD] = field.name
            it[Keys.PANE_A_SORT_ORDER] = order.name
            it[Keys.PANE_B_SORT_FIELD] = field.name
            it[Keys.PANE_B_SORT_ORDER] = order.name
        }
    }

    suspend fun setPanePath(paneId: PaneId, path: String) {
        dataStore.edit {
            if (paneId == PaneId.A) it[Keys.PANE_A_PATH] = path else it[Keys.PANE_B_PATH] = path
        }
    }

    suspend fun setActivePaneId(paneId: PaneId) {
        dataStore.edit { it[Keys.ACTIVE_PANE_ID] = paneId.name }
    }

    suspend fun setExplorerDisplayMode(mode: ExplorerDisplayMode) {
        dataStore.edit { it[Keys.DISPLAY_MODE] = mode.name }
    }

    suspend fun setPaneOrder(order: PaneOrder) {
        dataStore.edit { it[Keys.PANE_ORDER] = order.name }
    }

    suspend fun setMaximizedPaneId(paneId: PaneId?) {
        dataStore.edit { it[Keys.MAXIMIZED_PANE_ID] = paneId?.name ?: "" }
    }

    suspend fun setPaneSort(paneId: PaneId, field: SortField, order: SortOrder) {
        dataStore.edit {
            if (paneId == PaneId.A) {
                it[Keys.PANE_A_SORT_FIELD] = field.name
                it[Keys.PANE_A_SORT_ORDER] = order.name
            } else {
                it[Keys.PANE_B_SORT_FIELD] = field.name
                it[Keys.PANE_B_SORT_ORDER] = order.name
            }
        }
    }

    suspend fun setPaneViewMode(paneId: PaneId, viewMode: PaneViewMode) {
        dataStore.edit {
            if (paneId == PaneId.A) it[Keys.PANE_A_VIEW_MODE] = viewMode.name
            else it[Keys.PANE_B_VIEW_MODE] = viewMode.name
        }
    }

    suspend fun setSplitFraction(fraction: Float) {
        dataStore.edit { it[Keys.SPLIT_FRACTION] = fraction.coerceIn(0.28f, 0.72f) }
    }

    suspend fun toggleFavorite(path: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_PATHS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(path)) {
                current.remove(path)
            }
            prefs[Keys.FAVORITE_PATHS] = current
        }
    }

    suspend fun removeFavorite(path: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_PATHS]?.toMutableSet() ?: return@edit
            current.remove(path)
            prefs[Keys.FAVORITE_PATHS] = current
        }
    }
}
