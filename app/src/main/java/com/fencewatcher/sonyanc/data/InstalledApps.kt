package com.fencewatcher.sonyanc.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap

class AppEntry(val pkg: String, val label: String, val isMedia: Boolean)

/** Apps the user can pick as a playback source. Needs the `<queries>` entries in the manifest. */
object InstalledApps {

    fun load(context: Context, seen: List<String>, selected: Set<String>): List<AppEntry> {
        val pm = context.packageManager
        val launchable = pm.activities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))
            .associate { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        val mediaPkgs = pm.services(Intent("android.media.browse.MediaBrowserService"))
            .map { it.serviceInfo.packageName }.toSet()

        val all = HashMap<String, String>(launchable)
        // Sessions seen earlier and apps already chosen stay listed even if the launcher query misses them.
        for (p in seen + selected) if (p !in all) all[p] = labelOrPackage(pm, p)
        all.remove(context.packageName)

        return all.map { (pkg, label) -> AppEntry(pkg, label, pkg in mediaPkgs || pkg in seen || pkg in selected) }
            .sortedBy { it.label.lowercase() }
    }

    private fun labelOrPackage(pm: PackageManager, pkg: String): String =
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

    @Suppress("DEPRECATION")
    private fun PackageManager.activities(i: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= 33) queryIntentActivities(i, PackageManager.ResolveInfoFlags.of(0)) else queryIntentActivities(i, 0)

    @Suppress("DEPRECATION")
    private fun PackageManager.services(i: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= 33) queryIntentServices(i, PackageManager.ResolveInfoFlags.of(0)) else queryIntentServices(i, 0)

    private val icons = object : LruCache<String, Bitmap>(48) {}

    fun icon(context: Context, pkg: String): Bitmap? {
        icons.get(pkg)?.let { return it }
        val bmp = runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96) }.getOrNull() ?: return null
        icons.put(pkg, bmp)
        return bmp
    }

    fun label(context: Context, pkg: String): String = labelOrPackage(context.packageManager, pkg)
}
