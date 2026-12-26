package dev.stringdeck.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import dev.stringdeck.data.iconFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Your own picture on a key, filling its square. A GIF moves (Android 9 and newer; before that its first frame shows). */
@Composable
fun KeyPicture(key: String, still: ImageBitmap, modifier: Modifier) {
    if (Build.VERSION.SDK_INT < 28 || !key.endsWith(".gif")) {
        Image(still, null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val ctx = LocalContext.current
    val moving by produceState<AnimatedImageDrawable?>(null, key) {
        value = withContext(Dispatchers.IO) {
            runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(iconFile(ctx, key))) as? AnimatedImageDrawable }.getOrNull()
        }
    }
    val gif = moving ?: return Image(still, null, modifier, contentScale = ContentScale.Crop)
    var frame by remember(gif) { mutableIntStateOf(0) }
    DisposableEffect(gif) {
        val main = Handler(Looper.getMainLooper())
        gif.callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) { frame++ }
            override fun scheduleDrawable(who: Drawable, what: Runnable, at: Long) { main.postAtTime(what, at) }
            override fun unscheduleDrawable(who: Drawable, what: Runnable) = main.removeCallbacks(what)
        }
        gif.start()
        onDispose { gif.stop(); gif.callback = null; main.removeCallbacksAndMessages(null) }
    }
    Canvas(modifier) {
        frame // drawn again for every new frame
        val w = gif.intrinsicWidth.toFloat()
        val h = gif.intrinsicHeight.toFloat()
        val k = maxOf(size.width / w, size.height / h)
        withTransform({ clipRect(); translate((size.width - w * k) / 2, (size.height - h * k) / 2); scale(k, k, androidx.compose.ui.geometry.Offset.Zero) }) {
            gif.setBounds(0, 0, gif.intrinsicWidth, gif.intrinsicHeight)
            drawIntoCanvas { gif.draw(it.nativeCanvas) }
        }
    }
}
