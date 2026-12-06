package com.tunemate.app.ui.screens.profile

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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.ui.components.CropShape
import com.tunemate.app.ui.components.ImageCropSheet
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** Output size of the profile photo (F-010: a 256 px picture shown as a circle). */
private const val AVATAR_PX = 256

/** Server limit for the data URL (F-010). */
private const val AVATAR_MAX_CHARS = 400_000

// ------------------------------------------------------------------ avatar display

/** Initials for the fallback avatar ("Naveen Kumar" -> "NK"). */
fun initialsOf(name: String?, email: String?): String {
    val source = (name?.takeIf { it.isNotBlank() } ?: email ?: "?").trim()
    val parts = source.split(Regex("\\s+")).filter { it.isNotEmpty() }
    val letters = if (parts.size > 1) "${parts.first().first()}${parts.last().first()}" else source.take(2)
    return letters.uppercase()
}

/**
 * The account picture: the stored data URL decoded off the main thread, or initials on navy.
 */
@Composable
fun AvatarImage(avatar: String?, name: String?, email: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, avatar) {
        value = if (avatar.isNullOrBlank()) null else withContext(Dispatchers.Default) { decodeDataUrl(avatar) }
    }
    BoxWithConstraints(modifier.clip(TuneShapes.circle).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
        val img = bitmap
        if (img != null) {
            Image(img, contentDescription = "Profile photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            val fontSize = with(LocalDensity.current) { (maxWidth * 0.38f).toSp() }
            Text(
                initialsOf(name, email),
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = fontSize, lineHeight = fontSize),
                color = TuneColors.OnNavy,
            )
        }
    }
}

private fun decodeDataUrl(dataUrl: String): ImageBitmap? = try {
    val comma = dataUrl.indexOf(',')
    if (!dataUrl.startsWith("data:image/") || comma < 0 || dataUrl.startsWith("data:image/svg")) null
    else {
        val bytes = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }
} catch (_: IllegalArgumentException) {
    null
}

// ------------------------------------------------------------------ crop sheet

/**
 * Round crop for a picked photo (F-010 / F-135): the shared ImageCropSheet with a circle frame;
 * the square under the circle is scaled to 256 px, encoded as JPEG and uploaded.
 */
@Composable
fun AvatarCropSheet(uri: Uri, upload: suspend (String) -> Unit, dismiss: () -> Unit) = ImageCropSheet(
    uri = uri,
    shape = CropShape.Circle,
    outPx = AVATAR_PX,
    title = "Profile photo",
    confirmLabel = "Use photo",
    onCropped = upload,
    dismiss = dismiss,
    maxChars = AVATAR_MAX_CHARS,
    maxZoom = 5f,
)
