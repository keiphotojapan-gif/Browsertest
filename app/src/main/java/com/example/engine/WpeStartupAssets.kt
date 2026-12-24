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
            val uiVersion = WKVersions.versionedAssets("ui_process")
            if (ServiceUtils.needAssets(app, uiVersion)) {
                copyTree(app.assets, abiSource(app.assets, "injected-bundles"),
                    File(app.filesDir, "injected-bundles"))
                copyTree(app.assets, "mime", File(app.filesDir, "mime"))
                complete(app, uiVersion)
            }
            // The service performs these extractions on its main looper.
            // Mark only fully successful copies as prepared.
            stageOptional(app, "web_process") {
                copyTree(app.assets, abiSource(app.assets, "gstreamer-1.0"),
                    File(app.filesDir, "gstreamer-1.0"))
                copyTree(app.assets, "fontconfig/fonts.conf",
                    File(app.filesDir, "fontconfig/fonts.conf"))
            }
            stageOptional(app, "network_process") {
                copyTree(app.assets, abiSource(app.assets, "gio"), File(app.filesDir, "gio"))
            }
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

    private fun stageOptional(app: Context, component: String, copy: () -> Unit) {
        val version = WKVersions.versionedAssets(component)
        if (!ServiceUtils.needAssets(app, version)) return
        try {
            copy()
            complete(app, version)
            android.util.Log.i("GlassStartup", "Prepared " + component)
        } catch (e: IOException) {
            android.util.Log.w("GlassStartup", "Using upstream asset fallback for " + component, e)
        }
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
