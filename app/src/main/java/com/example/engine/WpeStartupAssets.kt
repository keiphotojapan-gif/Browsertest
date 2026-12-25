package com.example.engine

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.wpewebkit.wpe.WKVersions
import org.wpewebkit.wpe.services.ServiceUtils

object WpeStartupAssets {
    private val lock = Mutex()

    suspend fun prepare(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            val app = context.applicationContext
            // Stock and locally built WPE libraries can have identical version
            // strings but incompatible extracted plugins. On the first launch
            // of this revision, replace only engine-owned extracted assets and
            // its plugin registry, before any WPE context/service is created.
            // Never delete browser history, cookies, preferences or site data.
            val migration = File(app.filesDir, "glass-source-assets-v2")
            if (!migration.exists()) {
                android.util.Log.i("GlassStartup", "Refreshing source-built WebKit assets")
                for (name in listOf("injected-bundles", "mime", "gstreamer-1.0", "fontconfig", "gio")) {
                    val dir = File(app.filesDir, name)
                    if (dir.exists() && !dir.deleteRecursively())
                        throw IOException("Cannot replace engine asset directory: " + name)
                }
                for (component in listOf("ui_process", "web_process", "network_process")) {
                    val marker = File(app.filesDir, WKVersions.versionedAssets(component))
                    if (marker.exists() && !marker.delete())
                        throw IOException("Cannot reset engine asset marker")
                }
                val registry = File(app.cacheDir, "registry.bin")
                if (registry.exists() && !registry.delete())
                    throw IOException("Cannot reset engine plugin registry")
            }
            val uiVersion = WKVersions.versionedAssets("ui_process")
            if (ServiceUtils.needAssets(app, uiVersion)) {
                copyTree(app.assets, abiSource(app.assets, "injected-bundles"),
                    File(app.filesDir, "injected-bundles"))
                copyTree(app.assets, "mime", File(app.filesDir, "mime"))
                complete(app, uiVersion)
            }
            // The service performs these extractions on its main looper.
            // Mark only fully successful copies as prepared.
            stageRequired(app, "web_process") {
                copyTree(app.assets, abiSource(app.assets, "gstreamer-1.0"),
                    File(app.filesDir, "gstreamer-1.0"))
                copyTree(app.assets, "fontconfig/fonts.conf",
                    File(app.filesDir, "fontconfig/fonts.conf"))
            }
            stageRequired(app, "network_process") {
                copyTree(app.assets, abiSource(app.assets, "gio"), File(app.filesDir, "gio"))
            }
            if (!migration.exists() && !migration.createNewFile())
                throw IOException("Cannot mark completed source asset migration")
        }
    }

    private fun abiSource(assets: AssetManager, path: String): String =
        Build.SUPPORTED_ABIS.asSequence().map { "$path/$it" }
            .firstOrNull { assets.list(it)?.isNotEmpty() == true }
            ?: throw IOException("No assets for current ABI: $path")

    private fun complete(app: Context, version: String) {
        ServiceUtils.saveAssetsVersion(app, version)
        if (ServiceUtils.needAssets(app, version)) throw IOException("Asset marker could not be saved")
    }

    private fun stageRequired(app: Context, component: String, copy: () -> Unit) {
        val version = WKVersions.versionedAssets(component)
        if (!ServiceUtils.needAssets(app, version)) return
        copy()
        complete(app, version)
        android.util.Log.i("GlassStartup", "Prepared " + component)
    }

    private fun copyTree(assets: AssetManager, source: String, target: File) {
        val children = assets.list(source).orEmpty()
        if (children.isNotEmpty()) {
            if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create asset directory")
            for (child in children) copyTree(assets, "$source/$child", File(target, child))
        } else {
            target.parentFile?.mkdirs()
            val temporary = File(target.parentFile, target.name + ".part")
            try {
                assets.open(source).use { input ->
                    temporary.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
                if (!temporary.renameTo(target)) throw IOException("Cannot install asset")
            } finally {
                if (temporary.exists()) temporary.delete()
            }
        }
    }
}
