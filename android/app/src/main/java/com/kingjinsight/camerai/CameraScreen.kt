package com.kingjinsight.camerai

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import android.util.Rational
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Camera frame width relative to the viewfinder, so the model sees what lies outside it. */
private const val CONTEXT = 1.5f
private const val ZOOM_SETTLE_MS = 600L

/** Fastest the camera zoom moves (x per second); small per-frame steps keep the digital crop's catch-up invisible. */
private const val ZOOM_IN_RATE = 2.5f
private const val ZOOM_OUT_RATE = 6f
private const val LEVEL_DEGREES = 1.5f
/** After a pinch or zoom tap, auto framing waits this long before it may start. */
private const val MANUAL_ZOOM_QUIET_MS = 600L
private val VIEWFINDER_SHAPE = RoundedCornerShape(24.dp)

private val Amber = Color(0xFFFFC83D)
private val Green = Color(0xFF4CD964)
private val SignatureColor = Color(0xFF5A6B8C)
private val RingColors = listOf(Color(0xFF5EE7FF), Color(0xFF8C7BFF), Color(0xFFFF6FB5), Color(0xFFFFC83D))
/** Dark edge drawn under overlay lines so they stay visible on bright scenes. */
private val Halo = Color.Black.copy(alpha = 0.35f)

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) { context.getSharedPreferences("camera_settings", Context.MODE_PRIVATE) }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setResolutionSelector(ratio4x3().build())
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val engine = remember { GuidanceEngine() }
    var tick by remember { mutableLongStateOf(0L) }
    val motion = remember { MotionTracker(context) { tick = SystemClock.elapsedRealtime() } }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var zoomPresets by remember { mutableStateOf(listOf(1f)) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var userZoom by remember { mutableFloatStateOf(1f) }
    // Zoom last requested from the camera, and the zoom its frames actually arrive at (lags while changing).
    var cameraZoom by remember { mutableFloatStateOf(1f) }
    var frameZoom by remember { mutableFloatStateOf(1f) }
    var frameZoomReported by remember { mutableStateOf(false) }
    var cameraTarget by remember { mutableFloatStateOf(1f) }
    var zoomRamp by remember { mutableStateOf<Job?>(null) }
    var captureScale by remember { mutableFloatStateOf(1f) }
    var zoomChangedAt by remember { mutableLongStateOf(0L) }
    var heads by remember { mutableStateOf<List<Box>>(emptyList()) }
    var ultraWideWarningShown by remember { mutableStateOf(false) }
    var showUltraWideWarning by remember { mutableStateOf(false) }
    var autoCapture by remember(preferences) { mutableStateOf(preferences.getBoolean("auto_capture", true)) }
    var capturing by remember { mutableStateOf(false) }
    var aiEnabled by remember { mutableStateOf(true) }
    var autoZoomEnabled by remember { mutableStateOf(true) }
    var square by remember(preferences) { mutableStateOf(preferences.getBoolean("square_aspect", false)) }
    var settingsOpen by remember { mutableStateOf(false) }
    var showGrid by remember(preferences) { mutableStateOf(preferences.getBoolean("show_grid", false)) }
    var showLevel by remember(preferences) { mutableStateOf(preferences.getBoolean("show_level", false)) }
    var showDebug by remember(preferences) { mutableStateOf(preferences.getBoolean("show_debug", false)) }
    var inferenceMs by remember { mutableLongStateOf(0L) }
    var gain by remember { mutableFloatStateOf(0f) }
    var frozen by remember { mutableStateOf<Bitmap?>(null) }
    var lastPhoto by remember { mutableStateOf<Uri?>(null) }
    var viewerOpen by remember { mutableStateOf(false) }
    val zoomAnim = remember { Animatable(1f) }
    var chipZoom by remember { mutableStateOf<Job?>(null) }
    var manualZoomAt by remember { mutableLongStateOf(0L) }
    val autoFrame = remember { AutoFrame() }
    var autoStep by remember { mutableStateOf<AutoStep?>(null) }
    var autoJob by remember { mutableStateOf<Job?>(null) }

    // The viewfinder cannot be wider than the frames the camera is delivering: on a fast zoom-out it
    // lags a frame or two behind the fingers instead of showing black edges.
    val viewZoom = max(userZoom, frameZoom)

    /**
     * The model is built for 3:4 frames, so guidance also pauses in 1:1, and while the photo viewer covers
     * the camera. A function, so callbacks see the current value.
     */
    fun guiding() = aiEnabled && !square && !viewerOpen

    /** Walks the camera toward [cameraTarget] a little each display frame. */
    fun rampCamera() {
        val cam = camera ?: return
        if (zoomRamp?.isActive == true) return
        zoomRamp = scope.launch {
            var last = withFrameNanos { it }
            while (abs(cameraZoom - cameraTarget) > 0.001f) {
                val now = withFrameNanos { it }
                val dt = (now - last) / 1e9f
                last = now
                cameraZoom = if (cameraTarget > cameraZoom) {
                    min(cameraTarget, cameraZoom * exp(ln(ZOOM_IN_RATE) * dt))
                } else {
                    max(cameraTarget, cameraZoom / exp(ln(ZOOM_OUT_RATE) * dt))
                }
                cam.cameraControl.setZoomRatio(cameraZoom)
                // Devices that do not report per-frame zoom: assume each step applies right away.
                if (!frameZoomReported) frameZoom = cameraZoom
            }
        }
    }

    /** Zooming is digital at once; the camera follows ~CONTEXT wider and the crop tracks each frame's real zoom. */
    fun setZoom(requested: Float) {
        if (camera == null) return
        userZoom = requested.coerceIn(minZoom, maxZoom)
        cameraTarget = (userZoom / CONTEXT).coerceIn(minZoom, maxZoom)
        rampCamera()
    }

    fun cancelAutoFrame() {
        autoFrame.cancel()
        autoJob?.cancel()
        autoStep = null
    }

    /** A pinch or zoom tap takes over from any zoom animation. */
    fun onManualZoom() {
        cancelAutoFrame()
        chipZoom?.cancel()
        manualZoomAt = SystemClock.elapsedRealtime()
    }

    /** Drops the target and any running auto framing when guidance is switched or paused. */
    fun clearGuidance() {
        cancelAutoFrame()
        engine.reset()
        heads = emptyList()
        inferenceMs = 0L
        gain = 0f
    }

    fun startAutoFrame(goal: Float) {
        engine.markFramed()
        autoFrame.start(userZoom, goal, SystemClock.elapsedRealtime())
        autoStep = autoFrame.step(SystemClock.elapsedRealtime())
        autoJob = scope.launch {
            while (autoFrame.running) {
                withFrameNanos { }
                val step = autoFrame.step(SystemClock.elapsedRealtime()) ?: break
                step.zoom?.let { setZoom(it) }
                autoStep = step.takeUnless { it.done }
            }
        }
    }

    fun capture(automatic: Boolean = false) {
        val cam = camera ?: return
        if (automatic && autoStep != null) return
        if (capturing || (automatic && !motion.isAutoCaptureCalm(GuidanceEngine.HOLD_MS))) return
        capturing = true
        cancelAutoFrame()
        chipZoom?.cancel()
        zoomRamp?.cancel()
        captureScale = max(userZoom, frameZoom) / frameZoom
        frozen = previewView.bitmap
        // The saved photo is cropped to the same shape as the viewfinder.
        imageCapture.setCropAspectRatio(if (square) Rational(1, 1) else Rational(3, 4))
        scope.launch {
            try {
                // Shoot through the lens that natively matches the viewfinder instead of cropping the wide frame.
                if (abs(userZoom - cameraZoom) > 0.01f) {
                    cam.cameraControl.setZoomRatio(userZoom).await()
                    delay(400)
                }
                if (automatic && !motion.isAutoCaptureCalm(GuidanceEngine.HOLD_MS)) return@launch
                lastPhoto = takePicture(context, imageCapture)
                Toast.makeText(context, context.getString(R.string.toast_saved), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, context.getString(R.string.toast_capture_failed, e.message), Toast.LENGTH_LONG).show()
            } finally {
                runCatching { cam.cameraControl.setZoomRatio(cameraZoom).await() }
                zoomChangedAt = SystemClock.elapsedRealtime()
                delay(300)
                frozen = null
                capturing = false
                engine.reset()
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val model = CompositionModel(context)
        val subjects = SubjectDetector()
        val executor = Executors.newSingleThreadExecutor()
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ratio4x3().setResolutionStrategy(
                    ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                ).build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        val main = ContextCompat.getMainExecutor(context)
        analysis.setAnalyzer(executor, CompositionAnalyzer(
            model,
            subjects,
            zoom = {
                val settled = SystemClock.elapsedRealtime() - zoomChangedAt > ZOOM_SETTLE_MS
                if (guiding() && settled && !capturing && camera != null) ZoomSnapshot(frameZoom, max(userZoom, frameZoom)) else null
            },
            motion = motion,
            locked = { cz, rot -> engine.lockedFrameBox(cz, rot) },
        ) { suggestion, ms ->
            main.execute {
                // A frame analysed before guidance was paused must not lock a target.
                if (!guiding()) return@execute
                inferenceMs = ms
                gain = suggestion.gain
                engine.onSuggestion(suggestion)
                // Frame -> viewfinder coordinates: the viewfinder is a centered digital crop of the frame.
                val d = max(userZoom, frameZoom) / suggestion.cameraZoom
                heads = suggestion.heads.map { Box(0.5f + (it.cx - 0.5f) * d, 0.5f + (it.cy - 0.5f) * d, it.w * d, it.h * d) }
                tick = SystemClock.elapsedRealtime()
            }
        })

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            var lastFrameZoom = 0f
            val preview = Preview.Builder()
                .setResolutionSelector(ratio4x3().build())
                .reportFrameZoom { z ->
                    if (abs(z - lastFrameZoom) > 0.001f) {
                        lastFrameZoom = z
                        main.execute {
                            frameZoom = z
                            frameZoomReported = true
                            zoomChangedAt = SystemClock.elapsedRealtime()
                        }
                    }
                }
                .build()
            preview.surfaceProvider = previewView.surfaceProvider
            provider.unbindAll()
            val preferredSelector = runCatching { widestBackCamera(provider) }
                .getOrDefault(CameraSelector.DEFAULT_BACK_CAMERA)
            val cam = try {
                provider.bindToLifecycle(lifecycleOwner, preferredSelector, preview, analysis, imageCapture)
            } catch (preferredError: Exception) {
                runCatching { provider.unbindAll() }
                try {
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis, imageCapture)
                } catch (fallbackError: Exception) {
                    cameraError = "Camera unavailable: ${fallbackError.localizedMessage ?: "could not start the back camera"}"
                    camera = null
                    return@addListener
                }
            }
            cameraError = null
            minZoom = cam.cameraInfo.zoomState.value?.minZoomRatio ?: 1f
            maxZoom = cam.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f
            camera = cam
            engine.lens = runCatching { lensOf(cam.cameraInfo) }.getOrDefault(Lens.DEFAULT)
            cameraZoom = 1f
            cameraTarget = 1f
            frameZoom = 1f
            cam.cameraInfo.zoomState.observe(lifecycleOwner) {
                if (it.minZoomRatio != minZoom || it.maxZoomRatio != maxZoom) {
                    minZoom = it.minZoomRatio.takeIf { value -> value.isFinite() && value > 0f } ?: 1f
                    maxZoom = it.maxZoomRatio.takeIf { value -> value.isFinite() && value >= minZoom } ?: minZoom
                    zoomPresets = runCatching { buildZoomPresets(context, cam.cameraInfo, minZoom, maxZoom) }
                        .getOrElse { genericZoomPresets(minZoom, maxZoom) }
                    setZoom(userZoom)
                }
            }
            setZoom(1f)
        }, main)

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> motion.start()
                Lifecycle.Event.ON_PAUSE -> motion.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            motion.stop()
            analysis.clearAnalyzer()
            executor.execute {
                model.close()
                subjects.close()
            }
            executor.shutdown()
            runCatching { providerFuture.get().unbindAll() }
        }
    }

    // tick is the timestamp of the latest sensor/analysis update and drives recomposition.
    val guidance = if (guiding()) {
        engine.update(
            viewZoom, minZoom, motion.rotation, motion.steady, tick,
            maxZoom = maxZoom, framing = autoStep != null,
        )
    } else {
        Guidance(Phase.Searching)
    }

    LaunchedEffect(guidance.autoZoom, guidance.offAim, tick) {
        if (autoStep != null) {
            if (guidance.offAim || guidance.box == null) cancelAutoFrame()
            return@LaunchedEffect
        }
        val goal = guidance.autoZoom?.takeIf { autoZoomEnabled } ?: return@LaunchedEffect
        val userBusy = zoomAnim.isRunning || SystemClock.elapsedRealtime() - manualZoomAt < MANUAL_ZOOM_QUIET_MS
        if (!capturing && !userBusy) startAutoFrame(goal)
    }

    LaunchedEffect(camera, minZoom) {
        if (camera != null && !ultraWideWarningShown) {
            delay(300)
            if (minZoom >= 0.95f && !ultraWideWarningShown) {
                ultraWideWarningShown = true
                showUltraWideWarning = true
                try {
                    delay(4_000)
                } finally {
                    showUltraWideWarning = false
                }
            }
        }
    }

    LaunchedEffect(guidance.hold >= 1f, autoCapture, tick) {
        if (guidance.hold >= 1f && autoStep == null && autoCapture) capture(automatic = true)
    }

    BackHandler(enabled = settingsOpen) { settingsOpen = false }

    Column(
        Modifier
            .fillMaxSize()
            .background(Snow.Backdrop)
            .glassBackdrop(centerY = 0.8f)
            .systemBarsPadding()
    ) {
        // The margin comes before aspectRatio, so the viewfinder keeps the exact shape of the saved photo.
        // It always takes up a 3:4 space, so the controls below do not move when it turns square.
        Box(
            Modifier
                .padding(start = 10.dp, top = 6.dp, end = 10.dp)
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .wrapContentHeight()
                .aspectRatio(if (square) 1f else 3f / 4f)
                .clip(VIEWFINDER_SHAPE)
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        // A plain drag reports a zoom of exactly 1 and must not cancel anything.
                        if (!capturing && zoom != 1f) {
                            onManualZoom()
                            setZoom(userZoom * zoom)
                        }
                    }
                }
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(unbounded = true)
                    .aspectRatio(3f / 4f)
                    .graphicsLayer {
                        // Read here so a new frame zoom only redraws this layer, without recomposing the screen.
                        val scale = if (capturing) captureScale else max(userZoom, frameZoom) / frameZoom
                        scaleX = scale
                        scaleY = scale
                    }
            ) {
                AndroidView({ previewView }, Modifier.fillMaxSize())
                frozen?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                }
            }
            val horizon = if (showLevel) Geometry.horizon(motion.rotation) else null
            val guided = guiding()
            Canvas(Modifier.fillMaxSize()) { drawOverlay(guidance, autoStep, heads, horizon, showGrid, guided) }
            if (guided && !capturing && autoStep == null) {
                AnalyzingDotClusters(
                    Modifier.fillMaxSize(),
                    visible = guidance.phase == Phase.Searching,
                )
            }
            val cameraStatus = when {
                cameraError != null -> cameraError
                minZoom < 0.95f && cameraZoom < 0.95f -> "Ultra-wide active"
                minZoom >= 0.95f && showUltraWideWarning -> stringResource(R.string.ultra_wide_warning)
                else -> null
            }
            // The side padding keeps hints clear of the corner buttons; the open panel replaces them.
            if (!settingsOpen) Column(
                Modifier.align(Alignment.TopCenter).padding(top = 12.dp, start = 56.dp, end = 56.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (guided) {
                    HintChip(guidance, autoStep != null, autoCapture, onReframe = {
                        cancelAutoFrame()
                        engine.forgetFramed()
                        engine.reset()
                    })
                }
                cameraStatus?.let { StatusChip(it) }
                if (aiEnabled && square) StatusChip(stringResource(R.string.ai_paused_square))
                if (showDebug) {
                    StatusChip(
                        stringResource(R.string.debug_line, minZoom, maxZoom, viewZoom, frameZoom, inferenceMs, gain)
                    )
                }
            }
            ZoomControls(
                zoomPresets, minZoom, maxZoom, viewZoom, guidance.targetZoom.takeIf { autoStep == null },
                // The side padding keeps the chips clear of the wand button.
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 52.dp, end = 52.dp, bottom = 4.dp),
            ) { target ->
                onManualZoom()
                chipZoom = scope.launch {
                    zoomAnim.snapTo(viewZoom)
                    zoomAnim.animateTo(target.coerceIn(minZoom, maxZoom), tween(450)) { setZoom(value) }
                }
            }
            RoundButton(
                stringResource(R.string.auto_zoom),
                active = autoZoomEnabled,
                checked = autoZoomEnabled,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 8.dp),
                onClick = {
                    autoZoomEnabled = !autoZoomEnabled
                    if (!autoZoomEnabled) cancelAutoFrame()
                },
            ) { WandIcon(it, Modifier.size(22.dp)) }
            if (settingsOpen) {
                // A tap anywhere else on the viewfinder closes the panel.
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { settingsOpen = false } })
                SettingsPanel(Modifier.align(Alignment.TopEnd).padding(top = 58.dp, end = 10.dp)) {
                    SettingRow(stringResource(R.string.setting_grid), showGrid) {
                        showGrid = it
                        preferences.edit().putBoolean("show_grid", it).apply()
                    }
                    SettingRow(stringResource(R.string.setting_level), showLevel) {
                        showLevel = it
                        preferences.edit().putBoolean("show_level", it).apply()
                    }
                    SettingRow(stringResource(R.string.setting_debug), showDebug) {
                        showDebug = it
                        preferences.edit().putBoolean("show_debug", it).apply()
                    }
                }
            }
            // Blue while the crossed circle is in effect, that is while guidance is off.
            RoundButton(
                stringResource(R.string.ai_guidance),
                active = !aiEnabled,
                checked = aiEnabled,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                onClick = {
                    aiEnabled = !aiEnabled
                    clearGuidance()
                },
            ) { CrossedCircleIcon(it, Modifier.size(22.dp)) }
            RoundButton(
                stringResource(R.string.settings),
                active = settingsOpen,
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                onClick = { settingsOpen = !settingsOpen },
            ) { SettingsIcon(it, Modifier.size(22.dp)) }
        }

        // The control pill sits midway in the space left under the viewfinder.
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AspectButton(square) {
                if (!capturing) {
                    square = !square
                    preferences.edit().putBoolean("square_aspect", square).apply()
                    clearGuidance()
                }
            }
        }
        // Floating control pill. The shutter stays centred whatever the side controls measure.
        Box(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(percent = 50), shadow = 12.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Box(Modifier.align(Alignment.CenterStart)) { Thumbnail(lastPhoto, context) {
                if (!capturing) {
                    viewerOpen = true
                    clearGuidance()
                }
            } }
            Box(Modifier.align(Alignment.Center)) {
                Shutter(if (guidance.phase == Phase.Aligned && autoStep == null && autoCapture) guidance.hold else 0f) { capture() }
            }
            Box(Modifier.align(Alignment.CenterEnd)) {
                AutoCaptureControl(autoCapture) { enabled ->
                    autoCapture = enabled
                    preferences.edit().putBoolean("auto_capture", enabled).apply()
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Text(
                stringResource(R.string.signature),
                color = SignatureColor, fontSize = 11.sp, letterSpacing = 1.sp,
                fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    if (viewerOpen) PhotoViewer { newest, loaded ->
        // The last photo may have been deleted in the viewer.
        if (loaded) lastPhoto = newest
        viewerOpen = false
    }
}

private fun DrawScope.drawOverlay(
    g: Guidance,
    auto: AutoStep?,
    heads: List<Box>,
    horizon: Horizon?,
    grid: Boolean,
    guided: Boolean,
) {
    val w = size.width
    val h = size.height
    val faint = Color.White.copy(alpha = 0.45f)
    if (grid) for (i in 1..2) {
        haloLine(faint, Offset(w * i / 3, 0f), Offset(w * i / 3, h), 1.dp.toPx())
        haloLine(faint, Offset(0f, h * i / 3), Offset(w, h * i / 3), 1.dp.toPx())
    }
    for (head in heads) {
        haloRoundRect(
            Color.White.copy(alpha = 0.8f),
            topLeft = Offset(head.left * w, head.top * h),
            size = GSize(head.w * w, head.h * h),
            radius = 12.dp.toPx(),
            width = 1.5.dp.toPx(),
        )
    }
    val center = Offset(w / 2, h / 2)
    val box = g.box
    val color = if (g.phase == Phase.Aligned) Green else Amber
    // The center ring is for aiming at the target, so it goes away with the guidance.
    if (guided) {
        drawCircle(Halo, 16.dp.toPx(), center, style = Stroke(4.dp.toPx()))
        drawCircle(Color.White, 16.dp.toPx(), center, style = Stroke(2.dp.toPx()))
    }
    horizon?.let { drawLevel(it, center) }
    if (auto != null) {
        if (box != null) drawAutoFrame(box, auto)
        return
    }
    // Once aligned the framing is the viewfinder itself, so nothing is left to mark.
    if (box == null || g.phase != Phase.Guiding) return

    val dot = Offset(box.cx * w, box.cy * h)
    val inside = dot.x in 0f..w && dot.y in 0f..h
    if (inside) {
        if (g.pan != null) {
            haloLine(color, center, dot, 2.dp.toPx(), PathEffect.dashPathEffect(floatArrayOf(14f, 14f)))
        }
        drawTargetRing(dot)
    } else {
        // Target center left the viewfinder: arrow on the border pointing at it.
        val angle = atan2(dot.y - center.y, dot.x - center.x)
        val inset = 36.dp.toPx()
        // Larger at the top and bottom, where buttons and zoom controls sit over the preview.
        val topInset = 72.dp.toPx()
        val bottomInset = 100.dp.toPx()
        val reach = min(
            if (cos(angle) != 0f) (w / 2 - inset) / abs(cos(angle)) else Float.MAX_VALUE,
            if (sin(angle) != 0f) (h / 2 - if (sin(angle) > 0f) bottomInset else topInset) / abs(sin(angle)) else Float.MAX_VALUE,
        )
        val tip = Offset(center.x + cos(angle) * reach, center.y + sin(angle) * reach)
        val back = 26.dp.toPx()
        val side = 14.dp.toPx()
        val path = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(tip.x - back * cos(angle) - side * sin(angle), tip.y - back * sin(angle) + side * cos(angle))
            lineTo(tip.x - back * cos(angle) + side * sin(angle), tip.y - back * sin(angle) - side * cos(angle))
            close()
        }
        // Wider strokes under and over the fill give the arrow rounded corners.
        drawPath(path, Halo, style = Stroke(7.dp.toPx(), join = StrokeJoin.Round))
        drawPath(path, color, style = Stroke(4.dp.toPx(), join = StrokeJoin.Round))
        drawPath(path, color)
    }
}

private fun DrawScope.drawTargetRing(at: Offset) {
    val radius = 11.dp.toPx()
    drawCircle(Halo, radius, at, style = Stroke(6.dp.toPx()))
    // The first colour repeats at the end so the sweep has no seam.
    drawCircle(Brush.sweepGradient(RingColors + RingColors.first(), center = at), radius, at, style = Stroke(4.dp.toPx()))
}

/** The ring growing into a rounded frame around the suggested shot [box], with everything outside dimmed. */
private fun DrawScope.drawAutoFrame(box: Box, step: AutoStep) {
    val e = step.expand
    fun mix(a: Float, b: Float) = a + (b - a) * e
    val ring = 11.dp.toPx()
    val inset = 2.dp.toPx()
    val dot = Offset(box.cx * size.width, box.cy * size.height)
    // A shot wider than the viewfinder is drawn along its edges until the zoom brings it into view.
    val left = mix(dot.x - ring, max(inset, box.left * size.width))
    val top = mix(dot.y - ring, max(inset, box.top * size.height))
    val right = mix(dot.x + ring, min(size.width - inset, (box.left + box.w) * size.width))
    val bottom = mix(dot.y + ring, min(size.height - inset, (box.top + box.h) * size.height))
    if (right <= left || bottom <= top) return
    val corner = CornerRadius(mix(ring, 24.dp.toPx()))

    val outside = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(0f, 0f, size.width, size.height))
        addRoundRect(RoundRect(Rect(left, top, right, bottom), corner))
    }
    drawPath(outside, Color.Black.copy(alpha = 0.55f * e * step.border))

    val topLeft = Offset(left, top)
    val frameSize = GSize(right - left, bottom - top)
    drawRoundRect(Halo, topLeft, frameSize, corner, style = Stroke(6.dp.toPx()), alpha = step.border)
    drawRoundRect(
        Brush.linearGradient(RingColors, start = topLeft, end = Offset(right, bottom)),
        topLeft, frameSize, corner, style = Stroke(4.dp.toPx()), alpha = step.border,
    )
}

private fun DrawScope.haloLine(color: Color, start: Offset, end: Offset, width: Float, effect: PathEffect? = null) {
    drawLine(Halo, start, end, width + 2.dp.toPx(), cap = StrokeCap.Round, pathEffect = effect)
    drawLine(color, start, end, width, cap = StrokeCap.Round, pathEffect = effect)
}

private fun DrawScope.haloRoundRect(color: Color, topLeft: Offset, size: GSize, radius: Float, width: Float) {
    drawRoundRect(Halo, topLeft, size, CornerRadius(radius), style = Stroke(width + 2.dp.toPx()))
    drawRoundRect(color, topLeft, size, CornerRadius(radius), style = Stroke(width))
}

/** Line along the true horizon beside the center ring, with fixed ticks to line it up against; green when level. */
private fun DrawScope.drawLevel(h: Horizon, center: Offset) {
    val color = if (abs(h.rollDegrees) < LEVEL_DEGREES) Green else Color.White.copy(alpha = 0.9f)
    val dir = Offset(h.dx, h.dy)
    val gap = 24.dp.toPx()
    val reach = size.width * 0.28f
    val tick = 14.dp.toPx()
    for (side in listOf(-1f, 1f)) {
        haloLine(color, center + dir * (side * gap), center + dir * (side * reach), 2.dp.toPx())
        val x = center.x + side * (reach + 6.dp.toPx())
        haloLine(color.copy(alpha = 0.7f), Offset(x, center.y), Offset(x + side * tick, center.y), 2.dp.toPx())
    }
}

@Composable
private fun HintChip(g: Guidance, framing: Boolean, autoCapture: Boolean, onReframe: () -> Unit) {
    // The ring hint only makes sense while the ring itself is on screen.
    val ringVisible = g.box?.let { it.cx in 0f..1f && it.cy in 0f..1f } == true
    val text = if (framing) stringResource(R.string.hint_framing) else when (g.phase) {
        Phase.Searching -> stringResource(R.string.hint_analyzing_title)
        Phase.Good -> stringResource(R.string.hint_good)
        Phase.Guiding ->
            if (g.pan != null && ringVisible) stringResource(R.string.hint_aim_ring)
            else g.pan?.label() ?: g.zoom?.label() ?: stringResource(R.string.hint_good)
        Phase.Aligned -> stringResource(if (autoCapture) R.string.hint_aligned_auto else R.string.hint_aligned_manual)
    }
    val subtitle = if (g.phase == Phase.Searching) stringResource(R.string.hint_analyzing_subtitle) else null
    var displayedText by remember { mutableStateOf(text) }
    var displayedSubtitle by remember { mutableStateOf(subtitle) }
    val hintAlpha = remember { Animatable(1f) }
    LaunchedEffect(text, subtitle) {
        delay(120)
        hintAlpha.animateTo(0f, tween(120))
        displayedText = text
        displayedSubtitle = subtitle
        hintAlpha.animateTo(1f, tween(180))
    }
    val color = when (g.phase) {
        Phase.Aligned, Phase.Good -> Green
        Phase.Guiding -> Amber
        Phase.Searching -> Snow.Accent
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.glassSurface(RoundedCornerShape(percent = 50), overCamera = true)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).snowSurface(CircleShape, elevation = 1.dp, colors = listOf(color, color, color)))
            Column(
                Modifier.padding(start = 8.dp).graphicsLayer { alpha = hintAlpha.value },
                horizontalAlignment = Alignment.Start,
            ) {
                Text(displayedText, color = Snow.Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                if (displayedSubtitle != null) {
                    Text(displayedSubtitle!!, color = Snow.Ink.copy(alpha = 0.78f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (g.phase == Phase.Guiding || g.phase == Phase.Aligned) {
            Row(
                Modifier.padding(top = 8.dp)
                    .glassPressable(RoundedCornerShape(percent = 50), onClick = onReframe)
                    .glassSurface(RoundedCornerShape(percent = 50), overCamera = true, shadow = 6.dp)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReframeIcon(Snow.Accent, Modifier.size(13.dp))
                Text(stringResource(R.string.hint_reframe), color = Snow.AccentDeep, fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

/**
 * Lightweight particle field for analysis. Particle data is generated once; the Canvas draw pass
 * only reads primitive arrays and issues draw calls. One frame clock drives the whole field.
 */
@Composable
private fun AnalyzingDotClusters(modifier: Modifier = Modifier, visible: Boolean) {
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val animationScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
    }
    val staticMode = animationScale <= 0f
    val clock = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val opacity = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val field = remember(density) {
        val dp = density.density
        val count = 140
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        val phases = FloatArray(count)
        val radii = FloatArray(count)
        val colors = Array(count) { Color.Transparent }
        val group = IntArray(count)
        val member = IntArray(count)
        val palette = arrayOf(
            Color(0xFF8DEBE4),
            Color(0xFF80DDF0),
            Color(0xFF9BCFF5),
            Color(0xFFB8C7F5),
            Color(0xFFC9B8F0),
            Color(0xFFE5B5D9),
        )
        for (i in 0 until count) {
            val col = i % 14
            val row = i / 14
            val jitterX = (((i * 37 + 11) % 17) - 8) / 100f
            val jitterY = (((i * 23 + 5) % 19) - 9) / 110f
            xs[i] = ((col + 0.5f) / 14f + jitterX / 14f).coerceIn(0.015f, 0.985f)
            ys[i] = ((row + 0.5f) / 10f + jitterY / 10f).coerceIn(0.015f, 0.985f)
            group[i] = i / 7
            member[i] = i % 7
            val g = group[i]
            val gr = g / 4
            val gc = g % 4
            phases[i] = (gr + gc) / 7f
            radii[i] = (0.78f + ((i * 13) % 7) * 0.075f) * dp
            val p = ((xs[i] * 0.58f + ys[i] * 0.42f) * (palette.size - 1))
                .toInt().coerceIn(0, palette.lastIndex)
            colors[i] = palette[p]
        }
        ParticleField(xs, ys, phases, radii, colors, group, member, 4f * dp, 1.5f * dp)
    }

    LaunchedEffect(staticMode, visible) {
        if (staticMode) {
            opacity.floatValue = if (visible) 0.72f else 0f
            clock.floatValue = 0f
        } else {
            var previous = 0L
            while (true) {
                withFrameNanos { now ->
                    if (previous != 0L) {
                        val delta = (now - previous) / 1_000_000_000f
                        clock.floatValue += delta
                        val target = if (visible) 1f else 0f
                        val duration = if (visible) 0.18f else 0.30f
                        val step = (delta / duration).coerceIn(0f, 1f)
                        opacity.floatValue = if (visible) {
                            (opacity.floatValue + step).coerceAtMost(1f)
                        } else {
                            (opacity.floatValue - step).coerceAtLeast(0f)
                        }
                    }
                    previous = now
                }
                if (!visible && opacity.floatValue <= 0.001f) break
            }
        }
    }

    Canvas(modifier) {
        val alpha = opacity.floatValue
        if (alpha <= 0.001f) return@Canvas

        val w = size.width
        val h = size.height
        val time = if (staticMode) 0.82f else clock.floatValue
        val cycle = 3.35f
        val count = field.xs.size
        for (i in 0 until count) {
            val g = field.groups[i]
            val member = field.members[i]
            val wave = field.phases[i] * 0.72f
            val elapsed = time - wave
            val local = if (elapsed < 0f) -0.01f else elapsed % cycle
            val bloom = when {
                local < 0.22f -> 0f
                local < 0.52f -> ((local - 0.22f) / 0.30f) * 0.22f
                local < 1.30f -> 0.22f + ((local - 0.52f) / 0.78f) * 0.78f
                local < 2.35f -> 1f
                local < 2.95f -> 1f - ((local - 2.35f) / 0.60f) * 0.78f
                else -> 0f
            }
            val anchorCol = g % 4
            val anchorRow = g / 4
            val anchorX = w * (anchorCol + 0.5f) / 4f
            val anchorY = h * (anchorRow + 0.5f) / 5f
            val targetX = field.xs[i] * w
            val targetY = field.ys[i] * h
            val x = anchorX + (targetX - anchorX) * bloom
            val y = anchorY + (targetY - anchorY) * bloom
            val shimmer = 0.78f + 0.22f * sin(time * 3.2f + i * 0.71f)
            val color = field.colors[i]
            val particleAlpha = (alpha * shimmer * (0.30f + 0.70f * bloom)).coerceIn(0f, 1f)

            if (local >= 0f && bloom < 0.23f && (local < 0.52f || local >= 2.95f)) {
                if (local < 0.22f && member == 0) {
                    val pillAlpha = alpha * (1f - (local / 0.22f)).coerceIn(0f, 1f)
                    val halfW = field.pillLength * 0.5f
                    val halfH = field.pillThickness * 0.5f
                    val tilt = ((g % 5) - 2) * 4f
                    rotate(tilt, Offset(anchorX, anchorY)) {
                        drawRoundRect(
                            color.copy(alpha = pillAlpha * 0.82f),
                            Offset(anchorX - halfW, anchorY - halfH),
                            androidx.compose.ui.geometry.Size(field.pillLength, field.pillThickness),
                            androidx.compose.ui.geometry.CornerRadius(halfH),
                        )
                    }
                }
                if ((local >= 0.22f && local < 0.52f || local >= 2.95f) && member < 4) {
                    val dx = if (member % 2 == 0) -1f else 1f
                    val dy = if (member < 2) -1f else 1f
                    val spread = field.pillThickness * 0.9f
                    drawCircle(
                        color.copy(alpha = alpha * 0.88f),
                        field.radii[i] * 0.78f,
                        Offset(anchorX + dx * spread, anchorY + dy * spread),
                    )
                }
            } else if (particleAlpha > 0.01f) {
                val radius = field.radii[i] * (0.82f + 0.18f * shimmer)
                drawCircle(
                    color.copy(alpha = particleAlpha),
                    radius,
                    Offset(x, y),
                )
            }
        }
    }
}

private data class ParticleField(
    val xs: FloatArray,
    val ys: FloatArray,
    val phases: FloatArray,
    val radii: FloatArray,
    val colors: Array<Color>,
    val groups: IntArray,
    val members: IntArray,
    val pillLength: Float,
    val pillThickness: Float,
)

@Composable
private fun PanHint.label(): String = stringResource(
    when (this) {
        PanHint.TurnBack -> R.string.pan_turn_back
        PanHint.Left -> R.string.pan_left
        PanHint.Right -> R.string.pan_right
        PanHint.Up -> R.string.pan_up
        PanHint.Down -> R.string.pan_down
        PanHint.UpLeft -> R.string.pan_up_left
        PanHint.UpRight -> R.string.pan_up_right
        PanHint.DownLeft -> R.string.pan_down_left
        PanHint.DownRight -> R.string.pan_down_right
    }
)

@Composable
private fun ZoomHint.label(): String = when (this) {
    is ZoomHint.ZoomIn -> stringResource(R.string.zoom_in_to, ratio)
    is ZoomHint.ZoomOut -> stringResource(R.string.zoom_out_to, ratio)
    ZoomHint.StepBack -> stringResource(R.string.zoom_step_back)
}

/** Zoom chips along the bottom of the viewfinder, with the "Align" pill above them when there is a target. */
@Composable
private fun ZoomControls(
    presets: List<Float>,
    minZoom: Float,
    maxZoom: Float,
    current: Float,
    target: Float?,
    modifier: Modifier,
    onZoom: (Float) -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val reachable = target?.coerceIn(minZoom, maxZoom)
        if (reachable != null && abs(reachable - current) / current > 0.08f) {
            Text(
                stringResource(R.string.zoom_align, reachable),
                color = Snow.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .pressable { onZoom(reachable) }
                    .snowSurface(RoundedCornerShape(percent = 50), elevation = 6.dp, colors = Snow.Blue)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        // The highlighted chip is the stop at or just below the current zoom, and shows the actual value.
        val selected = presets.lastOrNull { it <= current + 0.05f } ?: presets.firstOrNull()
        Row(
            Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (p in presets) {
                val active = p == selected
                // The touch target is larger than the chip itself.
                Box(
                    Modifier.size(40.dp).glassPressable(CircleShape) { onZoom(p) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(if (active) 36.dp else 30.dp)
                            .glassSurface(CircleShape, overCamera = true, accent = active, shadow = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (active) zoomNumber(current) + "x" else zoomNumber(p),
                            color = if (active) Snow.White else Snow.Ink,
                            fontSize = if (active) 12.sp else 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

/** Short zoom label: ".5", "1", "2.4". */
private fun zoomNumber(zoom: Float): String =
    "%.1f".format(Locale.US, zoom).removeSuffix(".0").removePrefix("0")

@Composable
private fun Shutter(progress: Float, onClick: () -> Unit) {
    Box(
        Modifier
            .size(80.dp)
            .glassPressable(CircleShape, onClick = onClick)
            .glassSurface(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // The groove between the rim and the button holds the hold-progress ring.
        Canvas(Modifier.fillMaxSize()) {
            val inset = 6.dp.toPx()
            val arcSize = GSize(size.width - inset * 2, size.height - inset * 2)
            drawCircle(Snow.SoftGrey, size.minDimension / 2 - inset, style = Stroke(5.dp.toPx()))
            if (progress > 0f) {
                drawArc(
                    Green, -90f, 360f * progress, false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(5.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Box(Modifier.size(58.dp).snowSurface(CircleShape, elevation = 4.dp, colors = Snow.Blue))
    }
}

/** Card-shaped on/off switch; the whole card is the touch target. */
@Composable
private fun AutoCaptureControl(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Column(
        Modifier
            .glassPressable(RoundedCornerShape(22.dp), role = Role.Switch) { onCheckedChange(!checked) }
            .semantics { toggleableState = ToggleableState(checked) }
            .glassSurface(RoundedCornerShape(22.dp), shadow = 6.dp)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Auto capture", color = Snow.Ink, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        SnowSwitch(checked, Modifier.padding(top = 5.dp))
    }
}

/** The track and knob of a switch; the control around it handles the taps. */
@Composable
private fun SnowSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val knobOffset by animateDpAsState(if (checked) 18.dp else 0.dp, label = "switchKnob")
    Box(
        modifier
            .size(width = 42.dp, height = 24.dp)
            .snowSurface(
                RoundedCornerShape(percent = 50),
                elevation = 0.dp,
                colors = if (checked) Snow.Blue else Snow.Well,
            )
            .padding(3.dp)
    ) {
        Box(Modifier.offset(x = knobOffset).size(18.dp).snowSurface(CircleShape, elevation = 3.dp))
    }
}

@Composable
private fun StatusChip(text: String) {
    Text(
        text, color = Snow.Ink, fontSize = 10.sp, textAlign = TextAlign.Center,
        modifier = Modifier
            .padding(top = 8.dp)
            .glassSurface(RoundedCornerShape(14.dp), overCamera = true, shadow = 4.dp)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

/** Small round icon button over the viewfinder; [checked] is set for the on/off ones. */
@Composable
private fun RoundButton(
    description: String,
    active: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    checked: Boolean? = null,
    icon: @Composable (Color) -> Unit,
) {
    Box(
        modifier
            .size(40.dp)
            .glassPressable(CircleShape, role = if (checked != null) Role.Switch else Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                if (checked != null) toggleableState = ToggleableState(checked)
            }
            .glassSurface(CircleShape, overCamera = true, accent = active, shadow = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        icon(if (active) Snow.White else Snow.Ink)
    }
}

@Composable
private fun SettingsPanel(modifier: Modifier, rows: @Composable () -> Unit) {
    Column(
        modifier
            .width(200.dp)
            // Taps between the rows stay in the panel.
            .pointerInput(Unit) { detectTapGestures { } }
            .snowSurface(RoundedCornerShape(22.dp), elevation = 10.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        rows()
    }
}

@Composable
private fun SettingRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(role = Role.Switch) { onCheckedChange(!checked) }
            .semantics { toggleableState = ToggleableState(checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Snow.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        SnowSwitch(checked)
    }
}

/** Shows the current photo shape; a tap switches between 3:4 and 1:1. */
@Composable
private fun AspectButton(square: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .glassPressable(RoundedCornerShape(percent = 50), onClick = onClick)
            .glassSurface(RoundedCornerShape(percent = 50), shadow = 6.dp)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AspectIcon(square, Snow.Accent, Modifier.size(18.dp))
        Text(
            stringResource(if (square) R.string.aspect_ratio_square else R.string.aspect_ratio_portrait),
            color = Snow.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
private fun Thumbnail(uri: Uri?, context: Context, onOpen: () -> Unit) {
    val bitmap = remember(uri) {
        uri?.let { runCatching { context.contentResolver.loadThumbnail(it, Size(160, 160), null) }.getOrNull() }
    }
    Box(
        Modifier
            .size(56.dp)
            .glassPressable(RoundedCornerShape(20.dp), onClick = onOpen)
            .glassSurface(RoundedCornerShape(20.dp), shadow = 6.dp)
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        val photo = bitmap
        if (photo != null) {
            Image(
                photo.asImageBitmap(), null, Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Crop,
            )
        } else {
            PhotoIcon(Snow.SoftGrey, Modifier.size(28.dp))
        }
    }
}

/**
 * The back camera reaching the lowest zoom. Phones often list the main lens alone first (1x only),
 * with the logical multi-camera that includes the ultra-wide (e.g. 0.6x) under another id.
 */
private fun widestBackCamera(provider: ProcessCameraProvider): CameraSelector =
    provider.availableCameraInfos
        .filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
        .minByOrNull { it.zoomState.value?.minZoomRatio ?: 1f }
        ?.cameraSelector
        ?: CameraSelector.DEFAULT_BACK_CAMERA

/** Reports the zoom ratio each preview frame was actually captured at (camera thread). */
@OptIn(ExperimentalCamera2Interop::class)
private fun Preview.Builder.reportFrameZoom(onZoom: (Float) -> Unit) = apply {
    Camera2Interop.Extender(this).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            result.get(CaptureResult.CONTROL_ZOOM_RATIO)?.let(onZoom)
        }
    })
}

private fun ratio4x3() = ResolutionSelector.Builder()
    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)

@OptIn(ExperimentalCamera2Interop::class)
private fun lensOf(info: CameraInfo): Lens {
    val c = Camera2CameraInfo.from(info)
    val focals = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
    val sensor = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
    if (focals == null || focals.isEmpty() || sensor == null) return Lens.DEFAULT
    // 1x is the main camera, ~24 mm full-frame equivalent; distrust values far from a phone main lens.
    val diagonal = hypot(sensor.width, sensor.height)
    val focal = focals.minBy { abs(it * 43.27f / diagonal - 24f) }
    val fx = focal / min(sensor.width, sensor.height)
    return if (fx in 0.7f..1.4f) Lens(fx, fx * 0.75f) else Lens.DEFAULT
}

/**
 * Derives switch points from the logical camera's physical lenses. Ratios use focal length
 * divided by sensor short-side, so different physical sensor sizes are accounted for.
 * Camera2 metadata is vendor-dependent; callers deliberately wrap this in runCatching.
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun buildZoomPresets(context: Context, info: CameraInfo, minZoom: Float, maxZoom: Float): List<Float> {
    require(minZoom.isFinite() && maxZoom.isFinite() && minZoom > 0f && maxZoom >= minZoom)
    val cameraInfo = Camera2CameraInfo.from(info)
    val logicalFocals = cameraInfo.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
    val logicalSensor = cameraInfo.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        ?: error("Logical sensor size unavailable")
    val logicalDiagonal = hypot(logicalSensor.width, logicalSensor.height)
    val baseFocal = logicalFocals
        ?.minByOrNull { abs(it * 43.27f / logicalDiagonal - 24f) }
        ?.takeIf { it > 0f } ?: error("Logical focal length unavailable")
    val baseShortSide = min(logicalSensor.width, logicalSensor.height).takeIf { it > 0f }
        ?: error("Logical sensor dimensions unavailable")
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    val physicalIds = manager.getCameraCharacteristics(cameraInfo.cameraId).physicalCameraIds
    val physicalRatios = physicalIds.mapNotNull { id ->
        runCatching {
            val characteristics = manager.getCameraCharacteristics(id)
            val focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.firstOrNull()?.takeIf { it > 0f } ?: return@runCatching null
            val sensor = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                ?: return@runCatching null
            val shortSide = min(sensor.width, sensor.height).takeIf { it > 0f }
                ?: return@runCatching null
            (focal / shortSide) / (baseFocal / baseShortSide)
        }.getOrNull()
    }.filter { it.isFinite() && it >= minZoom && it <= maxZoom && abs(it - 1f) > 0.08f }
    require(physicalRatios.isNotEmpty()) { "No usable physical lens metadata" }
    return (listOf(minZoom, 1f) + physicalRatios + listOf(maxZoom))
        .filter { it.isFinite() && it >= minZoom && it <= maxZoom }
        .distinctBy { (it * 100f).toInt() }
        .sorted()
}

/** Bounded generic stops keep the UI usable even on phones with unusually large digital zoom. */
private fun genericZoomPresets(minZoom: Float, maxZoom: Float): List<Float> {
    if (!minZoom.isFinite() || !maxZoom.isFinite() || minZoom <= 0f || maxZoom < minZoom) return listOf(1f)
    val values = mutableListOf(minZoom, 1f, 2f, 3f, 5f, 10f, maxZoom)
    var stop = 16f
    repeat(12) {
        if (stop <= maxZoom) values.add(stop)
        stop *= 2f
    }
    return values.filter { it.isFinite() && it >= minZoom && it <= maxZoom }
        .distinctBy { (it * 100f).toInt() }
        .sorted()
}

private suspend fun takePicture(context: Context, capture: ImageCapture): Uri =
    suspendCancellableCoroutine { cont ->
        val name = "CamerAI_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/CamerAI")
        }
        val options = ImageCapture.OutputFileOptions
            .Builder(context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            .build()
        capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                val uri = output.savedUri
                if (uri != null) cont.resume(uri) else cont.resumeWithException(IllegalStateException("no uri"))
            }

            override fun onError(exception: ImageCaptureException) = cont.resumeWithException(exception)
        })
    }
