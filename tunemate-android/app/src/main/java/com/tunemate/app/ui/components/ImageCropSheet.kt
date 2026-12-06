package com.tunemate.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** The crop window: a circle (profile photo) or the whole square (playlist cover). */
enum class CropShape { Circle, Square }

/**
 * Crop step for a picked picture (F-010, F-061, F-135), shown inside an `Overlay.Sheet`: pinch or
 * use the slider to zoom, drag to place, then the square under the frame is scaled to [outPx] px
 * and encoded as a JPEG data URL (quality from 86 down in steps of 12 while it is longer than
 * [maxChars] characters, as the web ImageCrop). [onCropped] saves it (it may throw ApiException,
 * which is shown in the sheet); the sheet closes when it returns.
 */
@Composable
fun ImageCropSheet(
    uri: Uri,
    shape: CropShape,
    outPx: Int,
    title: String,
    confirmLabel: String,
    onCropped: suspend (String) -> Unit,
    dismiss: () -> Unit,
    maxChars: Int = 380_000,
    maxZoom: Float = 3f,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaded by produceState<Result<Bitmap>?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { decodeSampled(context, uri, 1600) ?: error("unreadable") } }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var boxPx by remember { mutableFloatStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val hint = if (shape == CropShape.Circle) "Pinch to zoom, drag to place it in the circle." else "Pinch to zoom, drag to place it in the square."

    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter).padding(bottom = Spacing.x5), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy)
        Spacer(Modifier.height(Spacing.x1))
        Text(hint, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
        Spacer(Modifier.height(Spacing.x4))

        val result = loaded
        val bitmap = result?.getOrNull()
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = min(maxWidth, 320.dp)
            when {
                result == null -> SkeletonBox(Modifier.size(side), TuneShapes.lg)
                bitmap == null -> Box(Modifier.size(side).clip(TuneShapes.lg).background(TuneColors.SurfaceDim), contentAlignment = Alignment.Center) {
                    Text("That picture could not be opened. Try another one.", style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(Spacing.x5))
                }
                else -> {
                    val image = remember(bitmap) { bitmap.asImageBitmap() }
                    Canvas(
                        Modifier
                            .size(side)
                            .clip(TuneShapes.lg)
                            .background(TuneColors.Fill)
                            .pointerInput(bitmap) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    zoom = (zoom * gestureZoom).coerceIn(1f, maxZoom)
                                    offset = clampOffset(offset + pan, bitmap, boxPx, zoom)
                                }
                            },
                    ) {
                        boxPx = size.width
                        val s = size.width
                        val scale = baseScale(bitmap, s) * zoom
                        val o = clampOffset(offset, bitmap, s, zoom)
                        val dw = bitmap.width * scale
                        val dh = bitmap.height * scale
                        drawImage(
                            image,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(bitmap.width, bitmap.height),
                            dstOffset = IntOffset((s / 2f + o.x - dw / 2f).toInt(), (s / 2f + o.y - dh / 2f).toInt()),
                            dstSize = IntSize(dw.toInt(), dh.toInt()),
                        )
                        if (shape == CropShape.Circle) {
                            val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, size)) }
                            clipPath(circle, clipOp = ClipOp.Difference) { drawRect(TuneColors.Scrim) }
                            drawCircle(TuneColors.OnNavy.copy(alpha = 0.8f), radius = s / 2f - 1f, style = Stroke(width = 2f))
                        } else {
                            drawRect(TuneColors.OnNavy.copy(alpha = 0.8f), style = Stroke(width = 2f))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(Spacing.x3))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ZoomOut, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(20.dp))
            Slider(
                value = zoom,
                onValueChange = { z ->
                    zoom = z
                    bitmap?.let { offset = clampOffset(offset, it, boxPx, z) }
                },
                valueRange = 1f..maxZoom,
                enabled = bitmap != null && !busy,
                colors = SliderDefaults.colors(thumbColor = TuneColors.Navy, activeTrackColor = TuneColors.Navy, inactiveTrackColor = TuneColors.SurfaceDim),
                modifier = Modifier.weight(1f).padding(horizontal = Spacing.x2),
            )
            Icon(Icons.Rounded.ZoomIn, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(20.dp))
        }
        if (problem != null) {
            Text(problem.orEmpty(), style = MaterialTheme.typography.bodySmall, color = TuneColors.Danger, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = Spacing.x2))
        }
        Spacer(Modifier.height(Spacing.x3))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.x3)) {
            SecondaryButton("Cancel", onClick = dismiss, enabled = !busy, modifier = Modifier.weight(1f))
            PrimaryButton(
                confirmLabel,
                onClick = {
                    val bmp = bitmap ?: return@PrimaryButton
                    busy = true
                    problem = null
                    scope.launch {
                        try {
                            val dataUrl = withContext(Dispatchers.Default) { cropToDataUrl(bmp, boxPx, zoom, offset, outPx, maxChars) }
                            if (dataUrl == null) {
                                problem = "That picture is too large. Try another one."
                            } else {
                                onCropped(dataUrl)
                                dismiss()
                            }
                        } catch (e: ApiException) {
                            problem = e.message
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = bitmap != null,
                loading = busy,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun baseScale(bitmap: Bitmap, box: Float): Float = max(box / bitmap.width, box / bitmap.height)

private fun clampOffset(o: Offset, bitmap: Bitmap, box: Float, zoom: Float): Offset {
    val scale = baseScale(bitmap, box) * zoom
    val maxX = ((bitmap.width * scale - box) / 2f).coerceAtLeast(0f)
    val maxY = ((bitmap.height * scale - box) / 2f).coerceAtLeast(0f)
    return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
}

/** The square under the frame as an [outPx] px JPEG data URL (null if it cannot fit [maxChars]). */
private fun cropToDataUrl(bitmap: Bitmap, box: Float, zoom: Float, rawOffset: Offset, outPx: Int, maxChars: Int): String? {
    val o = clampOffset(rawOffset, bitmap, box, zoom)
    val scale = baseScale(bitmap, box) * zoom
    val left = box / 2f + o.x - bitmap.width * scale / 2f
    val top = box / 2f + o.y - bitmap.height * scale / 2f
    val srcLeft = (-left / scale).coerceAtLeast(0f)
    val srcTop = (-top / scale).coerceAtLeast(0f)
    val srcSide = box / scale
    val src = Rect(
        srcLeft.toInt(),
        srcTop.toInt(),
        (srcLeft + srcSide).toInt().coerceAtMost(bitmap.width),
        (srcTop + srcSide).toInt().coerceAtMost(bitmap.height),
    )
    val out = Bitmap.createBitmap(outPx, outPx, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(out).drawBitmap(bitmap, src, Rect(0, 0, outPx, outPx), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    try {
        var quality = 86
        var url = toDataUrl(out, quality)
        while (url.length > maxChars && quality > 40) {
            quality -= 12
            url = toDataUrl(out, quality)
        }
        return url.takeIf { it.length <= maxChars }
    } finally {
        out.recycle()
    }
}

private fun toDataUrl(bitmap: Bitmap, quality: Int): String {
    val bytes = ByteArrayOutputStream().use { stream ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        stream.toByteArray()
    }
    return "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
}

/** Decodes [uri] at most [maxDim] px on the long side, upright per its EXIF orientation. */
private fun decodeSampled(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    val orientation = try {
        resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            ?: ExifInterface.ORIENTATION_NORMAL
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }
    val degrees = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (degrees == 0f) return decoded
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
}
