/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2026 The Catrobat Team
 * (<http://developer.catrobat.org/credits>)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * An additional term exception under section 7 of the GNU Affero
 * General Public License, version 3, is available at
 * http://developer.catrobat.org/license_additional_term
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.catrobat.catroid.ui.shortcut

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.scale
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.utils.FileMetaDataExtractor
import java.io.File

/**
 * Utility for creating and managing pinned home-screen shortcuts for Catroid projects.
 *
 * **ID strategy:** Shortcut ID = encoded directory name (unique per project). This is
 * the filesystem-safe encoding of the project name produced by
 * [FileMetaDataExtractor.encodeSpecialCharsForFileSystem]. The directory name is guaranteed
 * unique within Catroid's project root.
 *
 * A stable UUID is also stored in `code.xml` (see [org.catrobat.catroid.content.XmlHeader.getProjectUuid])
 * for future-proofing — e.g. if we later want to survive renames without re-pinning — but
 * the current shortcut ID is still the encoded directory name.
 */
@Suppress("TooGenericExceptionCaught", "SwallowedException")
object ShortcutHelper {

    private const val TAG = "ShortcutHelper"

    /**
     * POCO phones report [ShortcutManagerCompat.isRequestPinShortcutSupported] as true
     * but silently fail to create shortcuts. The feature is hidden on those devices.
     */
    fun isShortcutSupported(context: Context): Boolean =
        !isPocoDevice() && ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    fun isPocoDevice(): Boolean {
        val manufacturer = android.os.Build.MANUFACTURER
        val brand = android.os.Build.BRAND
        val model = android.os.Build.MODEL
        return manufacturer.contains("POCO", ignoreCase = true) ||
            brand.contains("POCO", ignoreCase = true) ||
            model.contains("POCO", ignoreCase = true)
    }

    /**
     * Loads the project screenshot bitmap from the project directory on a background thread.
     * Checks project root first, then searches scene subdirectories (which is where Catroid
     * typically stores automatic_screenshot.png and manual_screenshot.png).
     *
     * First attempts full-resolution ARGB_8888. On OutOfMemoryError, retries at half-resolution
     * with RGB_565. If both fail, returns null.
     */
    suspend fun loadProjectIcon(
        projectName: String,
        dispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Bitmap? = withContext(dispatcher) { loadProjectIconBlocking(projectName) }

    /**
     * Blocking variant of [loadProjectIcon]. Reads from disk, so call it off the main thread.
     */
    fun loadProjectIconBlocking(projectName: String): Bitmap? {
        val encodedName = FileMetaDataExtractor.encodeSpecialCharsForFileSystem(projectName)
        val projectDir = File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, encodedName)
        val screenshotFile = findScreenshotFile(projectDir) ?: return null
        return decodeBitmapWithFallback(screenshotFile.absolutePath)
    }

    /**
     * Searches for the best available screenshot file in the project directory.
     * Priority: manual_screenshot > automatic_screenshot.
     * Looks first in the project root, then in scene subdirectories.
     */
    private fun findScreenshotFile(projectDir: File): File? {
        if (!projectDir.exists() || !projectDir.isDirectory) return null

        // Check project root first
        val rootManual = File(projectDir, Constants.SCREENSHOT_MANUAL_FILE_NAME)
        if (rootManual.exists() && rootManual.length() > 0) return rootManual

        val rootAutomatic = File(projectDir, Constants.SCREENSHOT_AUTOMATIC_FILE_NAME)
        if (rootAutomatic.exists() && rootAutomatic.length() > 0) return rootAutomatic

        // Search scene subdirectories
        val sceneDirs = projectDir.listFiles { file -> file.isDirectory } ?: return null
        for (sceneDir in sceneDirs) {
            val manual = File(sceneDir, Constants.SCREENSHOT_MANUAL_FILE_NAME)
            if (manual.exists() && manual.length() > 0) return manual

            val automatic = File(sceneDir, Constants.SCREENSHOT_AUTOMATIC_FILE_NAME)
            if (automatic.exists() && automatic.length() > 0) return automatic
        }

        return null
    }

    private const val ICON_SIZE = 192 // px — standard adaptive icon size

    private fun decodeBitmapWithFallback(path: String): Bitmap? {
        // Attempt ARGB_8888
        try {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(path, options)
            if (bitmap != null) return scaleBitmap(bitmap)
        } catch (_: OutOfMemoryError) {
            Log.w(TAG, "OOM loading icon, retrying at half-resolution")
        }

        // Retry at half-resolution with RGB_565
        try {
            val options = BitmapFactory.Options().apply {
                inSampleSize = 2
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bitmap = BitmapFactory.decodeFile(path, options)
            if (bitmap != null) return scaleBitmap(bitmap)
        } catch (_: OutOfMemoryError) {
            Log.e(TAG, "OOM loading half-resolution icon, falling back to default")
        }

        return null
    }

    private fun scaleBitmap(source: Bitmap): Bitmap {
        if (source.width <= ICON_SIZE && source.height <= ICON_SIZE) return source
        val scaled = source.scale(ICON_SIZE, ICON_SIZE, true)
        if (scaled !== source) source.recycle()
        return scaled
    }

    /** Outcome of [pinProject]. */
    enum class PinResult {
        /** The launcher was asked to pin the shortcut. */
        REQUESTED,

        /** The project was already on the home screen; its shortcut was updated instead. */
        ALREADY_PINNED,

        /** The launcher refused the request or it could not be sent. */
        FAILED
    }

    /**
     * Requests a pinned shortcut for the given project. Must be called on the main thread.
     *
     * Also pushes a dynamic shortcut with the same ID so that
     * [updateShortcutOnRename] and [removeShortcutsForProjects] can manage it later.
     *
     * If the project already owns a shortcut, its ID is reused so the project never ends up
     * with two shortcut IDs. Otherwise the encoded project name is used as ID, unless that ID
     * is already owned by a different (renamed) project, in which case a distinct ID is
     * allocated so the other project's shortcut is never overwritten.
     *
     * If the project's shortcut is already pinned, its label and icon are updated and the pin
     * is not requested again, because some launchers would add a second identical icon.
     */
    fun pinProject(
        context: Context,
        projectName: String,
        icon: Bitmap? = null,
        shortcutLabel: String = projectName
    ): PinResult {
        val trackedShortcuts = getTrackedShortcuts(context)
        val ownShortcut = trackedShortcuts.firstOrNull { belongsToProject(it, projectName) }
        val shortcutId = ownShortcut?.id ?: allocateShortcutId(projectName, trackedShortcuts)
        val shortcutInfo =
            buildShortcutInfo(context, projectName, icon, shortcutId, shortcutLabel)

        if (ownShortcut != null) {
            updateExistingShortcut(context, ownShortcut, shortcutInfo)?.let { return it }
        } else {
            // Register as dynamic shortcut first — keeps it tracked for rename/delete lifecycle
            try {
                ShortcutManagerCompat.pushDynamicShortcut(context, shortcutInfo)
            } catch (e: Exception) {
                Log.w(TAG, "Could not push dynamic shortcut: ${e.message}")
            }
        }

        return requestPinWithCallback(context, shortcutInfo)
    }

    private fun updateExistingShortcut(
        context: Context,
        ownShortcut: ShortcutInfoCompat,
        shortcutInfo: ShortcutInfoCompat
    ): PinResult? {
        if (!ownShortcut.isEnabled) {
            try {
                ShortcutManagerCompat.enableShortcuts(context, listOf(shortcutInfo))
            } catch (e: Exception) {
                Log.w(TAG, "Could not enable existing shortcut: ${e.message}")
            }
        }
        try {
            ShortcutManagerCompat.updateShortcuts(context, listOf(shortcutInfo))
        } catch (e: Exception) {
            Log.w(TAG, "Could not update existing shortcut: ${e.message}")
        }
        return if (ownShortcut.isPinned) PinResult.ALREADY_PINNED else null
    }

    private fun requestPinWithCallback(
        context: Context,
        shortcutInfo: ShortcutInfoCompat
    ): PinResult {
        val callbackIntent = try {
            ShortcutManagerCompat.createShortcutResultIntent(context, shortcutInfo)
        } catch (e: Exception) {
            Log.w(TAG, "Could not create shortcut result intent: ${e.message}")
            null
        }
        val pendingIntent = callbackIntent?.let {
            PendingIntent.getBroadcast(
                context,
                shortcutInfo.id.hashCode(),
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val requested = try {
            ShortcutManagerCompat.requestPinShortcut(
                context,
                shortcutInfo,
                pendingIntent?.intentSender
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not request pin shortcut: ${e.message}")
            false
        }
        return if (requested) PinResult.REQUESTED else PinResult.FAILED
    }

    /**
     * Updates the label and intent of every shortcut owned by a project after a rename.
     *
     * Uses [ShortcutManagerCompat.updateShortcuts] to change the shortcuts in-place —
     * the home-screen icons stay, but their launch intents switch to the new name.
     * Shortcuts are matched by the project their launch intent targets, so the original
     * IDs are found even after multiple renames. Custom labels chosen by the user are kept;
     * labels that simply mirrored the old project name follow the new name.
     *
     * Reads the project icon from disk, so call it off the main thread.
     */
    fun updateShortcutOnRename(context: Context, oldName: String, newName: String) {
        val ownShortcuts = getTrackedShortcuts(context).filter { belongsToProject(it, oldName) }
        if (ownShortcuts.isEmpty()) return

        val icon = loadProjectIconBlocking(newName)
        val updatedShortcuts = ownShortcuts.map { existing ->
            val currentLabel = existing.shortLabel?.toString()
            val label = if (currentLabel.isNullOrBlank() || currentLabel == oldName) {
                newName
            } else {
                currentLabel
            }
            buildShortcutInfo(context, newName, icon, existing.id, label)
        }

        try {
            ShortcutManagerCompat.updateShortcuts(context, updatedShortcuts)
        } catch (e: Exception) {
            Log.w(
                TAG,
                "Could not update shortcut for rename '$oldName' -> '$newName': ${e.message}"
            )
        }
    }

    /** Updates only the shortcuts saved with a deleted project when Undo restores it under a new name. */
    fun updateShortcutsForRestoredProject(
        context: Context,
        shortcutIds: List<String>,
        oldName: String,
        newName: String
    ) {
        if (shortcutIds.isEmpty()) return

        try {
            val shortcutsById = getTrackedShortcuts(context).associateBy { it.id }
            val icon = loadProjectIconBlocking(newName)
            val updatedShortcuts = shortcutIds.mapNotNull { shortcutsById[it] }.map { existing ->
                val currentLabel = existing.shortLabel?.toString()
                val label = if (currentLabel.isNullOrBlank() || currentLabel == oldName) newName else currentLabel
                buildShortcutInfo(context, newName, icon, existing.id, label)
            }
            if (updatedShortcuts.isEmpty()) return
            ShortcutManagerCompat.updateShortcuts(context, updatedShortcuts)
        } catch (e: Exception) {
            Log.w(TAG, "Could not retarget restored project shortcuts '$oldName' -> '$newName': ${e.message}")
        }
    }

    /**
     * Removes shortcuts for deleted projects.
     *
     * Removes dynamic shortcuts and disables pinned shortcuts so they show
     * a "project not found" message if tapped.
     *
     * Note: Android does not allow apps to programmatically remove pinned shortcuts
     * from the home screen. Disabling is the closest the API offers — the launcher
     * will either hide or dim the icon depending on the device.
     */
    fun removeShortcutsForProjects(context: Context, projectNames: List<String>) {
        if (projectNames.isEmpty()) return

        val trackedShortcuts = getTrackedShortcuts(context)
        val shortcutIds = projectNames.flatMap { name ->
            trackedShortcuts.filter { belongsToProject(it, name) }.map { it.id }
        }.distinct()
        if (shortcutIds.isEmpty()) return

        disableShortcutIds(context, shortcutIds)
    }

    /**
     * Returns the IDs of all shortcuts whose launch intent targets the given project.
     */
    fun findShortcutIdsForProject(context: Context, projectName: String): List<String> =
        getTrackedShortcuts(context).filter { belongsToProject(it, projectName) }.map { it.id }

    /**
     * Removes and disables the given shortcut IDs.
     */
    fun disableShortcutIds(context: Context, shortcutIds: List<String>) {
        if (shortcutIds.isEmpty()) return

        // removeLongLivedShortcuts fully removes pinned shortcuts from the home screen
        try {
            ShortcutManagerCompat.removeLongLivedShortcuts(context, shortcutIds)
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove long-lived shortcuts: ${e.message}")
        }

        try {
            ShortcutManagerCompat.removeDynamicShortcuts(context, shortcutIds)
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove dynamic shortcuts: ${e.message}")
        }

        try {
            ShortcutManagerCompat.disableShortcuts(
                context,
                shortcutIds,
                context.getString(R.string.shortcut_project_not_found)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not disable shortcuts: ${e.message}")
        }
    }

    /**
     * Returns all dynamic and pinned shortcuts published by the app, de-duplicated by ID.
     * Pinned shortcuts are included so tracking survives eviction from the dynamic list.
     * They are listed first, so a shortcut that is both dynamic and pinned keeps its
     * pinned entry.
     */
    private fun getTrackedShortcuts(context: Context): List<ShortcutInfoCompat> {
        val dynamicShortcuts = try {
            ShortcutManagerCompat.getDynamicShortcuts(context)
        } catch (e: Exception) {
            emptyList()
        }
        val pinnedShortcuts = try {
            ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
        } catch (e: Exception) {
            emptyList()
        }
        return (pinnedShortcuts.orEmpty() + dynamicShortcuts.orEmpty()).distinctBy { it.id }
    }

    /**
     * A shortcut belongs to a project if its launch intent targets that project.
     * The editable label is deliberately ignored, as it does not identify a project.
     */
    private fun belongsToProject(shortcut: ShortcutInfoCompat, projectName: String): Boolean =
        targetProjectName(shortcut) == projectName

    private fun targetProjectName(shortcut: ShortcutInfoCompat): String? = try {
        shortcut.intent?.getStringExtra(ShortcutTrampolineActivity.EXTRA_PROJECT_NAME)
    } catch (e: Exception) {
        null
    }

    /**
     * Allocates a shortcut ID for a project that does not own one yet. Prefers the encoded
     * project name, but appends a numeric suffix if that ID is already in use (for example
     * by a project that was renamed after being pinned).
     */
    private fun allocateShortcutId(
        projectName: String,
        trackedShortcuts: List<ShortcutInfoCompat>
    ): String {
        val baseId = encodeShortcutId(projectName)
        val usedIds = trackedShortcuts.map { it.id }.toSet()
        if (baseId !in usedIds) return baseId
        var suffix = 2
        while ("${baseId}_$suffix" in usedIds) {
            suffix++
        }
        return "${baseId}_$suffix"
    }

    /**
     * Builds a [ShortcutInfoCompat] for a project.
     *
     * @param overrideId  If non-null, uses this as the shortcut ID instead of encoding the name.
     *                    Needed for rename where the ID must stay the same as the original.
     */
    private fun buildShortcutInfo(
        context: Context,
        projectName: String,
        icon: Bitmap?,
        overrideId: String? = null,
        shortcutLabel: String? = null
    ): ShortcutInfoCompat {
        val shortcutId = overrideId ?: encodeShortcutId(projectName)
        val label = if (!shortcutLabel.isNullOrBlank()) shortcutLabel else projectName

        val trampolineIntent = Intent(context, ShortcutTrampolineActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(ShortcutTrampolineActivity.EXTRA_PROJECT_NAME, projectName)
        }

        val iconCompat = if (icon != null) {
            IconCompat.createWithAdaptiveBitmap(icon)
        } else {
            IconCompat.createWithResource(context, R.drawable.ic_launcher_foreground)
        }

        return ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(label)
            .setLongLabel(label)
            .setLongLived(true)
            .setIcon(iconCompat)
            .setIntent(trampolineIntent)
            .build()
    }

    /**
     * Encodes a project name into the preferred shortcut ID (= encoded directory name).
     */
    private fun encodeShortcutId(projectName: String): String =
        FileMetaDataExtractor.encodeSpecialCharsForFileSystem(projectName)

    // --- MIUI / Xiaomi Compatibility ---

    private const val MIUI_INSTALL_SHORTCUT_OP_CODE = 10_017
    private const val PROBE_SYNC_DELAY_MS = 200L

    /**
     * Checks if the device is a Xiaomi-related brand (Redmi, POCO, etc.)
     */
    fun isXiaomiDevice(): Boolean {
        val manufacturer = android.os.Build.MANUFACTURER
        val brand = android.os.Build.BRAND
        return manufacturer.contains("Xiaomi", ignoreCase = true) ||
            manufacturer.contains("Redmi", ignoreCase = true) ||
            manufacturer.contains("POCO", ignoreCase = true) ||
            manufacturer.contains("Blackshark", ignoreCase = true) ||
            brand.contains("Xiaomi", ignoreCase = true) ||
            brand.contains("Redmi", ignoreCase = true) ||
            brand.contains("POCO", ignoreCase = true) ||
            brand.contains("Blackshark", ignoreCase = true)
    }

    /**
     * Architectural Note: Most OEM implementations (including MIUI) share a combined limit
     * for both dynamic and pinned shortcuts per activity (usually 5-10).
     *
     * Calling [ShortcutManagerCompat.getMaxShortcutCountPerActivity] before showing
     * the "Pin" UI ensures we don't present an option that the OS will reject.
     */
    fun canAddMoreShortcuts(context: Context): Boolean =
        ShortcutManagerCompat.getMaxShortcutCountPerActivity(context) > 0

    private fun isDynamicShortcutListFull(context: Context): Boolean = try {
        val maxCount = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
        val dynamicCount = ShortcutManagerCompat.getDynamicShortcuts(context).size
        maxCount > 0 && dynamicCount >= maxCount
    } catch (e: Exception) {
        // If the registry cannot be inspected, avoid modifying it
        true
    }

    /**
     * Performs a 'Silent Probe' to detect if shortcut creation is blocked by the OS.
     * This is a reliable fallback for Xiaomi/HyperOS when reflection checks are blocked.
     *
     * 1. Pushes a dummy dynamic shortcut.
     * 2. Waits 200ms to allow MIUI's throttled shortcut manager to sync.
     * 3. Checks if the shortcut actually exists in the dynamic list.
     * 4. Cleans up the dummy shortcut.
     *
     * The probe is skipped when the dynamic shortcut list is already full, because
     * [ShortcutManagerCompat.pushDynamicShortcut] would then evict a real project shortcut.
     */
    suspend fun probeIsShortcutCreationBlocked(
        context: Context,
        dispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Boolean = withContext(dispatcher) {
        if (!isShortcutSupported(context)) return@withContext true
        if (isDynamicShortcutListFull(context)) {
            Log.w(TAG, "Skipping silent probe: dynamic shortcut list is full")
            return@withContext false
        }

        val probeId = "miui_probe_${System.currentTimeMillis()}"
        val probeIntent = Intent(context, ShortcutTrampolineActivity::class.java).apply {
            action = Intent.ACTION_VIEW
        }
        val probeShortcut = ShortcutInfoCompat.Builder(context, probeId)
            .setShortLabel("Probe")
            .setIntent(probeIntent)
            .build()

        try {
            // 1. Push dummy
            ShortcutManagerCompat.pushDynamicShortcut(context, probeShortcut)

            // 2. Timeout guard: MIUI can be stale immediately after push
            kotlinx.coroutines.delay(PROBE_SYNC_DELAY_MS)

            // 3. Verify existence
            val dynamicShortcuts = ShortcutManagerCompat.getDynamicShortcuts(context)
            val exists = dynamicShortcuts.any { it.id == probeId }

            // 4. Cleanup
            ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(probeId))

            !exists // If it doesn't exist, creation is blocked
        } catch (e: Exception) {
            Log.w(TAG, "Silent probe failed: ${e.message}")
            false // Default to not blocked on error
        }
    }

    internal fun checkMiuiAppOpPermission(context: Context): Boolean? {
        val appOpsManager =
            context.getSystemService(Context.APP_OPS_SERVICE) as? android.app.AppOpsManager
                ?: return null

        // Try checkOpNoThrow first (API 19+)
        try {
            val method = appOpsManager.javaClass.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            val result = method.invoke(
                appOpsManager,
                MIUI_INSTALL_SHORTCUT_OP_CODE,
                android.os.Process.myUid(),
                context.packageName
            ) as? Int
            if (result != null) {
                return result == android.app.AppOpsManager.MODE_ALLOWED
            }
        } catch (e: Exception) {
            Log.w(TAG, "checkOpNoThrow failed, trying checkOp", e)
        }

        // Fallback to checkOp
        return try {
            val method = appOpsManager.javaClass.getMethod(
                "checkOp",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            val result = method.invoke(
                appOpsManager,
                MIUI_INSTALL_SHORTCUT_OP_CODE,
                android.os.Process.myUid(),
                context.packageName
            ) as? Int
            if (result != null) {
                result == android.app.AppOpsManager.MODE_ALLOWED
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "MIUI reflection failed", e)
            null
        }
    }

    /**
     * Verifies if shortcut permission is granted on Xiaomi/MIUI/HyperOS.
     * Tries reflection first, and gracefully falls back to the silent probe when
     * reflection is blocked on newer Android/HyperOS versions.
     */
    suspend fun verifyShortcutPermission(
        context: Context,
        dispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Boolean = withContext(dispatcher) {
        if (!isXiaomiDevice()) return@withContext true

        val appOpResult = checkMiuiAppOpPermission(context)
        if (appOpResult != null) {
            return@withContext appOpResult
        }

        // Silent probe fallback when reflection is blocked
        !probeIsShortcutCreationBlocked(context)
    }

    /**
     * Checks if the "Install shortcut" permission is granted on MIUI (synchronous fast path).
     * Uses reflection to access the hidden 'checkOp' method in AppOpsManager.
     */
    fun isShortcutPermissionGranted(context: Context): Boolean {
        if (!isXiaomiDevice()) return true

        return checkMiuiAppOpPermission(context) ?: true
    }

    /**
     * Launches the MIUI-specific Permission Editor activity.
     */
    fun openMiuiPermissionEditor(context: Context) {
        try {
            val intent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                putExtra("extra_pkgname", context.packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "MIUI Permission Editor not found, falling back to app settings", e)
            openStandardAppSettings(context)
        }
    }

    private fun openStandardAppSettings(context: Context) {
        try {
            val intent =
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = "package:${context.packageName}".toUri()
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open even standard app settings", e)
        }
    }
}
