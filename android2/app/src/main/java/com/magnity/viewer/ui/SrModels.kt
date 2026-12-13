package com.magnity.viewer.ui

import com.magnity.viewer.ui.ViewerViewModel.Companion.TAG
import android.app.Application
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.magnity.viewer.R
import com.magnity.viewer.pipeline.NcnnUpscaler
import com.magnity.viewer.pipeline.SrModelDownloader
import com.magnity.viewer.pipeline.SrTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/* ViewerViewModel, part: Thermal SR model files — what is installed, importing a package,
 * the sr-models download. The state lives in ViewerViewModel. */

/** True when a converted model for the frame size [grid] (w, h) is present on the device.
 *  The grid comes from the drawer's frame-size state: reading [ViewerViewModel.lastFrame]
 *  here made the whole drawer recompose on every frame shown. */
fun ViewerViewModel.ncnnModelInstalled(grid: Pair<Int, Int>?): Boolean {
    val (w, h) = grid ?: return false
    val ctx = getApplication<Application>()
    return NcnnUpscaler.isInstalled(ctx, w, h, srTier) ||
        NcnnUpscaler.isInstalled(ctx, w, h, SrTier.FULL)
}

/** Where to adb-push the .param/.bin — shown in the drawer. */
fun ViewerViewModel.ncnnModelDir(): String = NcnnUpscaler.modelDir(getApplication()).absolutePath

fun ViewerViewModel.refreshSrModelInfo() {
    viewModelScope.launch(Dispatchers.IO) { loadSrModelInfo() }
}

/** Blocking (file listing): [srImported] and [srTiers] from what is on disk. */
private fun ViewerViewModel.loadSrModelInfo() {
    val ctx = getApplication<Application>()
    srImported = SrTier.entries.associateWith { NcnnUpscaler.importedSizes(ctx, it) }
        .filterValues { it.isNotEmpty() }
    srTiers = NcnnUpscaler.availableTiers(ctx)
}

/** "Lite · 256x192, 192x256" for a notice. */
private fun ViewerViewModel.srModelText(tier: SrTier, sizes: List<String>) =
    str(srTierLabel(tier)) + " · " + sizes.joinToString()

/** Install a model package (zip of thermal_<w>x<h>_fp16.param/.bin) picked in the drawer;
 *  its size ([SrTier]) becomes the one in use — it is the model you meant to try. */
fun ViewerViewModel.importSrModel(uri: android.net.Uri) {
    val ctx = getApplication<Application>()
    viewModelScope.launch(Dispatchers.IO) {
        notice = try {
            val got = ctx.contentResolver.openInputStream(uri)
                ?.use { NcnnUpscaler.importPackage(ctx, it) }
                ?: error("cannot open the file")
            loadSrModelInfo()
            srTier = got.tier
            ncnnReload = true
            str(R.string.n_sr_imported, srModelText(got.tier, got.sizes))
        } catch (e: Throwable) {
            Log.e(TAG, "SR model import failed", e)
            str(R.string.n_sr_import_failed, e.message ?: "")
        }
    }
}

/** Back to the model built into the APK (every imported size is removed). */
fun ViewerViewModel.removeSrModel() {
    viewModelScope.launch(Dispatchers.IO) {
        NcnnUpscaler.removeImported(getApplication())
        loadSrModelInfo()
        srTier = SrTier.FULL
        ncnnReload = true
        notice = str(R.string.n_using_builtin)
    }
}

/** Look up the current frame size in `models.json` (fetched once per run; a failure,
 *  e.g. offline, is retried on the next call). Network only — nothing is downloaded. */
fun ViewerViewModel.checkSrRemote() {
    val fr = lastFrame ?: return
    val ctx = getApplication<Application>()
    viewModelScope.launch(Dispatchers.IO) {
        val list = srManifest ?: runCatching { SrModelDownloader.fetchManifest() }
            .onFailure { Log.i(TAG, "sr-models manifest: ${it.message}") }
            .getOrNull()?.also { srManifest = it } ?: return@launch
        srRemote = list.filter { "${fr.w}x${fr.h}" in it.sizes }.firstOrNull { pkg ->
            val have = SrTier.entries.maxOf {
                SrModelDownloader.installedVersion(NcnnUpscaler.modelDir(ctx, it), pkg.file)
            }
            pkg.version > maxOf(have, SrModelDownloader.BUILTIN_VERSION)
        }
    }
}

fun ViewerViewModel.downloadSrModel() {
    val pkg = srRemote ?: return
    if (srDownloadJob?.isActive == true) return
    val ctx = getApplication<Application>()
    srDownload = 0L to pkg.bytes
    srDownloadJob = viewModelScope.launch(Dispatchers.IO) {
        notice = try {
            val got = SrModelDownloader.download(
                ctx.cacheDir, pkg,
                onProgress = { done, total -> srDownload = done to total },
                isCancelled = { !isActive },
                dirFor = { NcnnUpscaler.modelDir(ctx, it) })
            loadSrModelInfo()
            srTier = got.tier
            ncnnReload = true
            srRemote = null
            str(R.string.n_sr_imported, srModelText(got.tier, got.sizes))
        } catch (e: java.util.concurrent.CancellationException) {
            str(R.string.n_sr_download_cancelled)
        } catch (e: Throwable) {
            Log.e(TAG, "SR model download failed", e)
            str(R.string.n_sr_download_failed, e.message ?: e.javaClass.simpleName)
        } finally {
            srDownload = null
        }
    }
}

fun ViewerViewModel.cancelSrDownload() {
    srDownloadJob?.cancel()
}
