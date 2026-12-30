package com.pocketscan.app.logo

import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.stamp.StampStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Puts the saved logo onto a page **by itself**, the moment that page is finished being cropped.
 *
 * Why on crop and not on capture: capturing only stores the photograph. Cropping and filtering
 * then *rewrites* the page image, which would wipe anything drawn on it beforehand. Saving a crop
 * is the point where a page becomes final, so that is where the logo belongs — and because it
 * runs again on every save, re-cropping a page re-stamps it too.
 *
 * Nothing here throws: an automatic step must never be able to break scanning.
 */
class AutoLogo(
    private val preferences: LogoPreferences,
    private val stampStore: StampStore,
    private val repository: DocumentRepository
) {

    fun isActive(): Boolean = preferences.isActive()

    /** Applies the saved logo to one page. Returns true when the page image changed. */
    suspend fun applyToPage(pageId: String): Boolean = withContext(Dispatchers.Default) {
        val setting = preferences.read() ?: return@withContext false
        if (!setting.enabled) return@withContext false

        runCatching {
            val stamp = stampStore.list().firstOrNull { it.id == setting.stampId }
                ?: return@runCatching false
            val placement = LogoPlacement.forCorner(setting.cornerOr, setting.size)
            repository.applyLogoToPage(pageId, stamp.path, placement)
        }.getOrDefault(false)
    }

    /**
     * Used after a restore from Drive or after the logo was deleted: if the saved setting points
     * at a logo that is no longer on this phone, the setting is switched off rather than left to
     * fail silently on every page.
     */
    fun disableIfMissing(): Boolean {
        val setting = preferences.read() ?: return false
        val exists = stampStore.list().any { it.id == setting.stampId }
        if (!exists) preferences.setEnabled(false)
        return !exists
    }
}
