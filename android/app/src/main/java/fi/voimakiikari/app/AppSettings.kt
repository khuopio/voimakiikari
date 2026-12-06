package fi.voimakiikari.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User options from the Options page, other than the alert switches (see GridAlerts). */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _compactLayout = MutableStateFlow(prefs.getBoolean(KEY_COMPACT, false))

    /** Production and Consumption fit on one screen: fewer cards, shorter charts. */
    val compactLayout: StateFlow<Boolean> = _compactLayout.asStateFlow()

    fun setCompactLayout(on: Boolean) {
        prefs.edit().putBoolean(KEY_COMPACT, on).apply()
        _compactLayout.value = on
    }

    private companion object {
        const val KEY_COMPACT = "compact_layout"
    }
}
