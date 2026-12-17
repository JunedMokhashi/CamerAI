package com.kingjinsight.camerai

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.format.Formatter
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private const val MAX_DECODE_SIDE = 2048

private data class Photo(
    val uri: Uri,
    val name: String,
    val takenAt: Long,
    val width: Int,
    val height: Int,
    val bytes: Long,
)

/** Full-screen browser for the photos in Pictures/CamerAI. [onClose] receives the newest one left. */
@Composable
fun PhotoViewer(onClose: (newest: Uri?, loaded: Boolean) -> Unit) {
    val context = LocalContext.current
    // Without this permission only photos saved by this install are visible, not those from before a reinstall.
    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    // Reloads on every resume: after the permission prompt, or after another app changed the folder.
    var reload by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        reload++
        onPauseOrDispose { }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { reload++ }
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            request.launch(permission)
        }
    }

    // Null until the first query has finished, so the empty state does not flash up.
    var photos by remember { mutableStateOf<List<Photo>?>(null) }
    LaunchedEffect(reload) {
        photos = withContext(Dispatchers.IO) { queryPhotos(context.contentResolver) }
    }
    val list = photos.orEmpty()

    val cache = remember {
        object : LruCache<Uri, Bitmap>((Runtime.getRuntime().maxMemory() / 4).toInt()) {
            override fun sizeOf(key: Uri, value: Bitmap) = value.allocationByteCount
        }
    }
    val pager = rememberPagerState { photos?.size ?: 0 }
    val current = list.getOrNull(pager.currentPage.coerceAtMost(list.lastIndex))
    var controls by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    // A pinch can begin just after a swipe has, which would leave the pager between two photos.
    LaunchedEffect(zoomed) { if (zoomed) pager.scrollToPage(pager.currentPage) }

    var deleting by remember { mutableStateOf<Uri?>(null) }
    val delete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        // The pager keeps its index, which now holds the next photo.
        if (result.resultCode == Activity.RESULT_OK) photos = photos?.filterNot { it.uri == deleting }
        deleting = null
    }
    // Deleting the last photo returns to the camera.
    var deletedAny by remember { mutableStateOf(false) }
    LaunchedEffect(photos) {
        if (deletedAny && photos?.isEmpty() == true) onClose(null, true)
    }

    val close = { onClose(list.firstOrNull()?.uri, photos != null) }
    BackHandler(onBack = close)

    Box(
        Modifier
            .fillMaxSize()
            .background(Snow.Backdrop)
            // Keeps touches away from the camera screen underneath.
            .pointerInput(Unit) { detectTapGestures { } }
            .systemBarsPadding()
    ) {
        if (photos?.isEmpty() == true) {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp)
                    .snowSurface(RoundedCornerShape(32.dp), elevation = 10.dp)
                    .padding(horizontal = 28.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PhotoIcon(Snow.Accent, Modifier.size(56.dp))
                Text(
                    stringResource(R.string.viewer_empty),
                    color = Snow.Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }

        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = !zoomed,
            beyondViewportPageCount = 1,
            key = { photos?.getOrNull(it)?.uri?.toString() ?: it },
        ) { page ->
            photos?.getOrNull(page)?.let { photo ->
                PhotoPage(
                    photo.uri,
                    cache,
                    current = page == pager.currentPage,
                    onZoomed = { zoomed = it },
                    onTap = { controls = !controls },
                )
            }
        }

        if (controls) {
            Box(
                Modifier.align(Alignment.TopStart).padding(12.dp)
                    .size(48.dp)
                    .pressable(onClick = close)
                    .semantics { contentDescription = context.getString(R.string.viewer_close) }
                    .snowSurface(CircleShape, elevation = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("×", color = Snow.Ink, fontSize = 30.sp, fontWeight = FontWeight.Light)
            }
        }

        if (controls && current != null) {
            Text(
                stringResource(R.string.viewer_counter, list.indexOf(current) + 1, list.size),
                color = Snow.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 22.dp)
                    .snowSurface(RoundedCornerShape(percent = 50), elevation = 5.dp)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
            Column(
                Modifier.align(Alignment.BottomCenter).padding(16.dp)
                    // Taps between the options must not reach the photo and hide them.
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                if (info) InfoCard(current)
                Row(
                    Modifier.fillMaxWidth()
                        .snowSurface(RoundedCornerShape(32.dp), elevation = 12.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    val item = Modifier.weight(1f)
                    BarItem(R.string.viewer_share, item, { share(context, current.uri) }) { ShareIcon(it, Modifier.size(24.dp)) }
                    BarItem(R.string.viewer_delete, item, {
                        // Android shows its own confirmation dialog before anything is deleted.
                        if (deleting == null) runCatching {
                            val pending = MediaStore.createDeleteRequest(context.contentResolver, listOf(current.uri))
                            deleting = current.uri
                            deletedAny = true
                            delete.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                        }.onFailure { deleting = null }
                    }) { TrashIcon(it, Modifier.size(24.dp)) }
                    BarItem(R.string.viewer_info, item, { info = !info }) { InfoIcon(it, Modifier.size(24.dp)) }
                    BarItem(R.string.viewer_open_with, item, { openWith(context, current.uri) }) {
                        OpenIcon(it, Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

/** One photo with pinch, double-tap and drag. While not zoomed, one-finger drags are left to the pager. */
@Composable
private fun PhotoPage(
    uri: Uri,
    cache: LruCache<Uri, Bitmap>,
    current: Boolean,
    onZoomed: (Boolean) -> Unit,
    onTap: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaded by produceState(initialValue = cache.get(uri)?.let { Result.success(it) }, uri) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { runCatching { decode(context.contentResolver, uri) } }
            value?.onSuccess { cache.put(uri, it) }
        }
    }
    var zoom by remember { mutableStateOf(PhotoZoom()) }
    LaunchedEffect(current, zoom.scale > 1f) {
        if (current) onZoomed(zoom.scale > 1f) else zoom = PhotoZoom()
    }
    val bitmap = loaded?.getOrNull()

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(bitmap) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tap ->
                        if (bitmap != null) {
                            val from = zoom
                            val to = if (from.scale > 1f) PhotoZoom() else from.transform(
                                DOUBLE_TAP_SCALE, tap.x - size.width / 2f, tap.y - size.height / 2f, 0f, 0f,
                                size.width.toFloat(), size.height.toFloat(),
                                bitmap.width.toFloat(), bitmap.height.toFloat(),
                            )
                            scope.launch {
                                animate(0f, 1f, animationSpec = tween(220)) { t, _ ->
                                    zoom = PhotoZoom(
                                        from.scale + (to.scale - from.scale) * t,
                                        from.x + (to.x - from.x) * t,
                                        from.y + (to.y - from.y) * t,
                                    )
                                }
                            }
                        }
                    },
                )
            }
            .pointerInput(bitmap) {
                if (bitmap == null) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dragging = false
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // Small jitters must not cancel a tap.
                        val moved = event.changes.firstOrNull { it.id == down.id }
                            ?.let { (it.position - down.position).getDistance() > viewConfiguration.touchSlop } == true
                        if (fingers > 1 || (zoom.scale > 1f && moved)) dragging = true
                        // There is no centroid when one finger lifts just as another lands.
                        val focus = event.calculateCentroid(useCurrent = false)
                        if (dragging && focus.isSpecified) {
                            val pan = event.calculatePan()
                            zoom = zoom.transform(
                                event.calculateZoom(),
                                focus.x - size.width / 2f, focus.y - size.height / 2f, pan.x, pan.y,
                                size.width.toFloat(), size.height.toFloat(),
                                bitmap.width.toFloat(), bitmap.height.toFloat(),
                            )
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.x
                    translationY = zoom.y
                },
                contentScale = ContentScale.Fit,
            )
        } else if (loaded?.isFailure == true) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PhotoIcon(Snow.SoftGrey, Modifier.size(72.dp))
                Text(
                    stringResource(R.string.viewer_load_failed),
                    color = Snow.Ink, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun BarItem(label: Int, modifier: Modifier, onClick: () -> Unit, icon: @Composable (Color) -> Unit) {
    Column(
        modifier.pressable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon(Snow.Accent)
        Text(
            stringResource(label), color = Snow.Ink, fontSize = 11.sp, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun InfoCard(photo: Photo) {
    val context = LocalContext.current
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(photo.takenAt))
    val resolution = if (photo.width > 0 && photo.height > 0) "${photo.width} × ${photo.height}" else "—"
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp)
            .snowSurface(RoundedCornerShape(24.dp), elevation = 10.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        InfoRow(R.string.viewer_info_date, date)
        InfoRow(R.string.viewer_info_resolution, resolution)
        InfoRow(R.string.viewer_info_size, Formatter.formatShortFileSize(context, photo.bytes))
        InfoRow(R.string.viewer_info_name, photo.name)
    }
}

@Composable
private fun InfoRow(label: Int, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(stringResource(label), color = Snow.Ink.copy(alpha = 0.7f), fontSize = 13.sp)
        Text(
            value, color = Snow.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
    }
}

/** Newest first. A failed query shows the empty state. */
private fun queryPhotos(resolver: ContentResolver): List<Photo> = runCatching {
    val columns = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.DATE_TAKEN,
        MediaStore.Images.Media.DATE_ADDED,
        MediaStore.Images.Media.WIDTH,
        MediaStore.Images.Media.HEIGHT,
        MediaStore.Images.Media.ORIENTATION,
        MediaStore.Images.Media.SIZE,
    )
    resolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        columns,
        "${MediaStore.Images.Media.RELATIVE_PATH} = ?",
        arrayOf("Pictures/CamerAI/"),
        "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC",
    )?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                // Width and height are stored as captured, before the rotation is applied.
                val turned = cursor.getInt(6) % 180 != 0
                val taken = cursor.getLong(2)
                add(
                    Photo(
                        uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)),
                        name = cursor.getString(1).orEmpty(),
                        takenAt = if (taken > 0) taken else cursor.getLong(3) * 1000,
                        width = cursor.getInt(if (turned) 5 else 4),
                        height = cursor.getInt(if (turned) 4 else 5),
                        bytes = cursor.getLong(7),
                    )
                )
            }
        }
    }.orEmpty()
}.getOrDefault(emptyList())

/** Downsampled decode. ImageDecoder also applies the photo's rotation. */
private fun decode(resolver: ContentResolver, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height, MAX_DECODE_SIDE))
    }

private fun share(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/*")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Lets the chooser's preview read the photo too.
    send.clipData = ClipData.newRawUri(null, uri)
    runCatching { context.startActivity(Intent.createChooser(send, null)) }
}

private fun openWith(context: Context, uri: Uri) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
