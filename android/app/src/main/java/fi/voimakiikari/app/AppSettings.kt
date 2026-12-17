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

    private val _startPage = MutableStateFlow(prefs.getString(KEY_START, null))

    /** Route of the tab the app opens on, or null for the default (Transfers). */
    val startPage: StateFlow<String?> = _startPage.asStateFlow()

    fun setStartPage(route: String) {
        prefs.edit().putString(KEY_START, route).apply()
        _startPage.value = route
    }

    private val _priceInCents = MutableStateFlow(prefs.getBoolean(KEY_PRICE_CENTS, true))
    private val _priceWithVat = MutableStateFlow(prefs.getBoolean(KEY_PRICE_VAT, true))

    /** Market page: prices in c/kWh (true) or €/MWh (false). */
    val priceInCents: StateFlow<Boolean> = _priceInCents.asStateFlow()

    /** Market page: prices with VAT 25.5 %. */
    val priceWithVat: StateFlow<Boolean> = _priceWithVat.asStateFlow()

    fun setPriceInCents(on: Boolean) {
        prefs.edit().putBoolean(KEY_PRICE_CENTS, on).apply()
        _priceInCents.value = on
    }

    fun setPriceWithVat(on: Boolean) {
        prefs.edit().putBoolean(KEY_PRICE_VAT, on).apply()
        _priceWithVat.value = on
    }

    fun setCompactLayout(on: Boolean) {
        prefs.edit().putBoolean(KEY_COMPACT, on).apply()
        _compactLayout.value = on
    }

    private companion object {
        const val KEY_COMPACT = "compact_layout"
        const val KEY_START = "start_page"
        const val KEY_PRICE_CENTS = "price_cents"
        const val KEY_PRICE_VAT = "price_vat"
    }
}
