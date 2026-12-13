package com.magnity.viewer.ui

import com.magnity.viewer.ui.ViewerViewModel.Registration
import com.magnity.viewer.ui.ViewerViewModel.Companion.AUTO_INVZ_ALPHA
import com.magnity.viewer.ui.ViewerViewModel.Companion.DEFAULT_FUSION_ZOOM
import com.magnity.viewer.ui.ViewerViewModel.Companion.IMG_MAX_INVZ
import com.magnity.viewer.ui.ViewerViewModel.Companion.PROMPT_TICKS
import com.magnity.viewer.ui.ViewerViewModel.Companion.WIZARD_MIN_DINVZ
import android.app.Application
import android.hardware.camera2.CameraMetadata
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.magnity.viewer.R
import com.magnity.viewer.pipeline.FusionCalibration
import com.magnity.viewer.usb.ThermalSource
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* ViewerViewModel, part: visible-camera fusion geometry — distance compensation, the
 * calibration file and the calibration wizard (PLAN_CALIBRATION.md, B). The state lives in
 * ViewerViewModel. */

/** The lens focus distance is trustworthy only at these calibration levels. */
fun ViewerViewModel.focusTrusted(): Boolean =
    focusCalibration == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE ||
    focusCalibration == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED

/** AUTO can drive the overlay whenever the lens reports a focus reading. */
private fun ViewerViewModel.autoDistanceReady(): Boolean = focusDiopters != null

/** The lens reading is used as diopters directly: a trusted lens, or an UNCALIBRATED
 *  one (often close in practice) until [focusMap] has learned from 2+ alignments. */
fun ViewerViewModel.focusRawAsDiopters(): Boolean = focusTrusted() || !focusMap.usable

/** Lens reading → 1/Z: as-is (see [focusRawAsDiopters]), else through [focusMap]. */
private fun ViewerViewModel.focusToInvZ(d: Float): Float =
    if (focusRawAsDiopters()) d.coerceAtLeast(0f) else focusMap.invZAt(d)

/** Distance source actually driving the overlay: AUTO falls back to MANUAL
 *  while the focus distance is unreported. */
fun ViewerViewModel.effectiveDistanceSource(): FusionCalibration.DistanceSource =
    if (fusionDistanceSource == FusionCalibration.DistanceSource.AUTO && !autoDistanceReady())
        FusionCalibration.DistanceSource.MANUAL
    else fusionDistanceSource

/** Display text for an inverse distance: "∞", "1.5 m", "10 m". */
fun ViewerViewModel.distanceText(invZ: Float): String {
    if (invZ <= 1e-4f) return "∞"
    val z = 1f / invZ
    return if (z >= 10f) "%.0f m".format(z) else "%.1f m".format(z)
}

/** Save the current slider alignment as a sample at 1/invZ; the same distance
 *  (within 1 cm⁻¹… tolerance) replaces its previous sample. */
fun ViewerViewModel.addCalibSample(invZ: Float, zoom: Float, dx: Float, dy: Float) {
    val rest = calibSamples.filter { kotlin.math.abs(it.invZ - invZ) > 1e-4f }
    // record the lens reading too: it teaches AUTO the focus → distance map
    calibSamples = (rest + FusionCalibration.CalibSample(invZ, zoom, dx, dy, checkedFocus(invZ, rest)))
        .sortedByDescending { it.invZ }
    fusionCalibJson = FusionCalibration.encodeSamples(calibSamples)
    calibPromptActive = false
}

/** Distance the Save dialog should suggest from the lens; null = no reading. */
fun ViewerViewModel.suggestedInvZ(): Float? = focusDiopters?.let { focusToInvZ(it) }

/** The align panel's Done. Leaving a prompt without saving snoozes it until the
 *  focus comes back into the calibrated range. */
fun ViewerViewModel.endAligning() {
    if (calibPromptActive) calibPromptSnoozed = true
    calibPromptActive = false
    fusionAligning = false
}

/** The prompt's Align button: seed the sliders from the fit's guess at the current
 *  distance — only a nudge should be needed — and open the panel. */
fun ViewerViewModel.startPromptedAlign() {
    val f = calibFit
    if (f.usable) {
        val d = focusDiopters
        val iz = if (d != null && autoDistanceReady()) focusToInvZ(d) else fusionManualInvZ
        val (z, x, y) = f.at(iz)
        fusionZoom = z; fusionDx = x; fusionDy = y
    }
    startAligning()
}

/** The prompt's dismiss: stay as we are until the focus is back in range. */
fun ViewerViewModel.dismissCalibPrompt() {
    calibPromptSnoozed = true
    calibPromptActive = false
}

/** ~2 Hz (main thread): raise the "align?" offer when the AUTO object distance sits
 *  more than [FusionCalibration.RANGE_TOL_M] outside the saved distances for
 *  [PROMPT_TICKS] ticks. The panel is NOT opened — the offer is a button over the
 *  image, so a passing focus change can't interrupt what you are looking at. */
internal fun ViewerViewModel.checkCalibRange() {
    val d = focusDiopters
    // AI 對齊 measures the distance from the picture: no offer needed
    if (!fusionOn || fusionDistanceSource != FusionCalibration.DistanceSource.AUTO ||
        d == null || afScanning || imageRanging()) { outOfRangeTicks = 0; return }
    // compare in 1/Z: on an untrusted lens the reading goes through the learned map
    if (FusionCalibration.inRange(focusToInvZ(d), calibSamples.map { it.invZ })) {
        outOfRangeTicks = 0
        calibPromptSnoozed = false
        calibPromptActive = false
        return
    }
    if (!fusionCalibPrompt || calibPromptSnoozed || fusionAligning) return
    if (++outOfRangeTicks < PROMPT_TICKS) return
    outOfRangeTicks = 0
    calibPromptActive = true
}

fun ViewerViewModel.exportCalibration(uri: android.net.Uri) {
    val text = FusionCalibration.encodeFile(FusionCalibration.CalibFile(
        fusionRotation, fusionZoom, fusionDx, fusionDy, calibSamples))
    viewModelScope.launch(Dispatchers.IO) {
        notice = runCatching {
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!
                .use { it.write(text.toByteArray()) }
            plural(R.plurals.n_calib_exported, calibSamples.size, calibSamples.size)
        }.getOrElse { str(R.string.n_export_failed, it.message ?: "") }
    }
}

fun ViewerViewModel.importCalibration(uri: android.net.Uri) {
    viewModelScope.launch(Dispatchers.IO) {
        val f = runCatching {
            getApplication<Application>().contentResolver.openInputStream(uri)!!
                .use { it.readBytes().decodeToString() }
        }.getOrNull()?.let { FusionCalibration.decodeFile(it) }
        withContext(Dispatchers.Main) {
            if (f == null) { notice = str(R.string.n_not_calib); return@withContext }
            fusionRotation = f.rotation
            fusionZoom = f.zoom; fusionDx = f.dx; fusionDy = f.dy
            calibSamples = f.samples.sortedByDescending { it.invZ }
            fusionCalibJson = FusionCalibration.encodeSamples(calibSamples)
            notice = plural(R.plurals.n_calib_imported, f.samples.size, f.samples.size)
        }
    }
}

fun ViewerViewModel.deleteCalibSample(index: Int) {
    calibSamples = calibSamples.filterIndexed { i, _ -> i != index }
    fusionCalibJson = FusionCalibration.encodeSamples(calibSamples)
}

fun ViewerViewModel.clearCalibSamples() {
    calibSamples = emptyList()
    fusionCalibJson = FusionCalibration.encodeSamples(calibSamples)
}

/** The lens reading to store with a sample at [invZ], or null (with a notice) when it
 *  contradicts the readings already in [others] — see [FusionCalibration.focusConsistent]. */
private fun ViewerViewModel.checkedFocus(invZ: Float, others: List<FusionCalibration.CalibSample>): Float? {
    val d = focusDiopters ?: return null
    if (FusionCalibration.focusConsistent(d, invZ, others)) return d
    notice = str(R.string.n_focus_dropped, distanceText(invZ))
    return null
}

// ---- calibration wizard (PLAN_CALIBRATION.md, B) ------------------------------

/** tan of the visible camera's half field of view along upright x / y; null = the
 *  phone doesn't report its optics, and only the advanced wizard can run. */
private fun ViewerViewModel.uprightFovTan(): Pair<Float, Float>? {
    val (tx, ty) = rgbCamera.fovTan ?: return null
    // the upright frame's width runs along the sensor's y when it is mounted 90°/270°
    return if (fusionRotation == 90 || fusionRotation == 270) ty to tx else tx to ty
}

fun ViewerViewModel.wizardSimpleAvailable(): Boolean = rgbCamera.fovTan != null

/** Simple run, past the far step: 1/Z of the alignment on the sliders now, from its
 *  shift against the far sample. Null = not applicable, or not clearly nearer yet. */
fun ViewerViewModel.wizardComputedInvZ(): Float? {
    if (!wizardSimple || fusionBaselineCm <= 0f) return null
    val far = wizardTaken[1] ?: return null
    val (tx, ty) = uprightFovTan() ?: return null
    return FusionCalibration.invZFromParallax(far, fusionDx, fusionDy, tx, ty,
                                              fusionBaselineCm / 100f)
        .takeIf { it >= far.invZ + WIZARD_MIN_DINVZ }
}

/** Starting zoom from the two lenses' fields of view (the phone reports its own; see
 *  [ThermalSource.focalPx]); null = the phone camera doesn't report its optics. */
/** The zoom the overlay uses without a calibration: the sliders' once moved off the
 *  default, else the optics' estimate ([estimatedZoom]: Camera2's field of view and the
 *  thermal camera's focal length) — the fixed 1.6 was ~25 % off for a MAG160 / 4117
 *  (≈ 2.2) or a Tiny1C (≈ 1.3) on a typical main camera, more than AI 對齊 can hide:
 *  it moves the overlay, it does not scale it. */
fun ViewerViewModel.zoomInEffect(ow: Int? = lastFrame?.w): Float =
    if (fusionZoom == DEFAULT_FUSION_ZOOM) estimatedZoom(ow) ?: fusionZoom else fusionZoom

/** The live align panel: its sliders start from the zoom in effect, not the default. */
fun ViewerViewModel.startAligning() {
    if (fusionZoom == DEFAULT_FUSION_ZOOM) estimatedZoom()?.let { fusionZoom = it }
    fusionAligning = true
}

/** The panel's Reset: the optics' zoom (the default where there is none), no offset. */
fun ViewerViewModel.resetAlignSliders() {
    fusionZoom = estimatedZoom() ?: DEFAULT_FUSION_ZOOM
    fusionDx = 0f; fusionDy = 0f
}

/** [ow]: the oriented thermal width; a composable passes its frame-size state instead of
 *  the default (reading [ViewerViewModel.lastFrame] there recomposes on every frame). */
fun ViewerViewModel.estimatedZoom(ow: Int? = lastFrame?.w): Float? {
    val vis = uprightFovTan()?.first ?: return null
    val w = ow ?: return null
    return (vis / (w / 2f / sdk.focalPx)).takeIf { it in 1f..3f }
}

fun ViewerViewModel.startWizard() {
    wizardBackup = Triple(fusionZoom, fusionDx, fusionDy)
    wizardTaken = emptyMap()
    fusionAligning = false
    wizardStep = 0
}

/** Intro → first distance: zoom from the optics, offsets from the old calibration if any. */
fun ViewerViewModel.wizardBegin(simple: Boolean) {
    wizardSimple = simple
    estimatedZoom()?.let { fusionZoom = it }
    calibFit.takeIf { it.usable }?.let { f -> fusionDx = f.dxAt(0f); fusionDy = f.dyAt(0f) }
    fusionAligning = true
    wizardStep = 1
}

/** The distance for this step was entered: pre-set X/Y from what is known so far, so
 *  only a nudge is left — the line once two distances exist, else the far sample. */
fun ViewerViewModel.wizardSeed(invZ: Float) {
    val ss = wizardTaken.values.toList()
    when {
        ss.map { it.invZ }.distinct().size >= 2 ->
            FusionCalibration.fit(ss).let { fusionDx = it.dxAt(invZ); fusionDy = it.dyAt(invZ) }
        ss.isNotEmpty() -> { fusionDx = ss[0].dx; fusionDy = ss[0].dy }
    }
}

/** Save the current alignment for this step at the measured [invZ]; ZOOM stays from the
 *  first step on, so every sample shares it. */
fun ViewerViewModel.wizardSave(invZ: Float) {
    val step = wizardStep ?: return
    val others = wizardTaken.filterKeys { it != step }
    val s = FusionCalibration.CalibSample(invZ, fusionZoom, fusionDx, fusionDy,
                                          checkedFocus(invZ, others.values.toList()))
    wizardTaken = others + (step to s)
    if (s.focusD != null || focusDiopters == null) notice = str(R.string.n_wizard_saved, distanceText(invZ))
    wizardAdvance()
}

fun ViewerViewModel.wizardSkip() = wizardAdvance()

/** Go to the next step that has no sample yet, else the summary. */
private fun ViewerViewModel.wizardAdvance() {
    val n = wizardSteps.size
    val next = (1..n).firstOrNull { it !in wizardTaken && it > (wizardStep ?: 0) }
    wizardStep = next ?: (n + 1)
    fusionAligning = next != null
}

/** Summary → take one step again. */
fun ViewerViewModel.wizardRedo(step: Int) {
    // simple run: the nearer points' distances were worked out from the far one
    wizardTaken = if (wizardSimple && step == 1) emptyMap() else wizardTaken - step
    wizardStep = step
    fusionAligning = true
}

/** Replace the calibration with this run's samples and let the lens drive the distance. */
fun ViewerViewModel.wizardFinish() {
    val ss = wizardTaken.values.sortedByDescending { it.invZ }
    if (ss.map { it.invZ }.distinct().size < 2) return
    calibSamples = ss
    fusionCalibJson = FusionCalibration.encodeSamples(calibSamples)
    fusionDistanceSource = FusionCalibration.DistanceSource.AUTO
    calibPromptActive = false
    wizardEnd()
    notice = str(R.string.n_wizard_done)
}

fun ViewerViewModel.wizardCancel() {
    wizardBackup?.let { (z, x, y) -> fusionZoom = z; fusionDx = x; fusionDy = y }
    wizardEnd()
}

private fun ViewerViewModel.wizardEnd() {
    wizardStep = null
    wizardTaken = emptyMap()
    wizardBackup = null
    fusionAligning = false
}

/** Inverse distance in effect this frame (render thread): AI 對齊's image distance
 *  once it has one, else the distance source's. */
internal fun ViewerViewModel.currentInvZ(): Float {
    val s = sourceInvZ()                       // keeps the focus filter running under AI
    return if (imageRanging()) (imgInvZ ?: s).coerceAtMost(IMG_MAX_INVZ) else s
}

internal fun ViewerViewModel.sourceInvZ(): Float {
    val src = effectiveDistanceSource()
    if (src != lastDistSrc) {           // seed the filter on entry — no jump
        lastDistSrc = src
        if (src == FusionCalibration.DistanceSource.AUTO)
            autoInvZ = rgbCamera.focusDiopters?.let { focusToInvZ(it) } ?: 0f
    }
    return when (src) {
        FusionCalibration.DistanceSource.INFINITY -> 0f
        FusionCalibration.DistanceSource.MANUAL -> fusionManualInvZ
        FusionCalibration.DistanceSource.AUTO -> {
            // trusted diopters are already 1/Z in m⁻¹ (0 = ∞); else learned map
            val d = rgbCamera.focusDiopters
            if (d != null && d >= 0f) autoInvZ += AUTO_INVZ_ALPHA * (focusToInvZ(d) - autoInvZ)
            autoInvZ
        }
    }
}

internal fun ViewerViewModel.registration(invZ: Float): Registration {
    if (fusionAligning) return Registration(fusionZoom, fusionDx, fusionDy)
    val f = calibFit
    return if (f.usable) f.at(invZ).let { (z, x, y) -> Registration(z, x, y) }
           else Registration(zoomInEffect(), fusionDx, fusionDy)
}
