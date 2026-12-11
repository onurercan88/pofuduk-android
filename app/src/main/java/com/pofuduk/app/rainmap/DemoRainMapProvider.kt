package com.pofuduk.app.rainmap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapContent
import com.pofuduk.core.rainmap.RainMapFrame
import com.pofuduk.core.rainmap.RainMapManifest
import com.pofuduk.core.rainmap.RainMapProviding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Demo mode: a few made-up showers drifting east, so the screen can be seen with sample data. */
object DemoRainMapProvider : RainMapProviding {
    override suspend fun content(now: Instant): RainMapContent = withContext(Dispatchers.Default) {
        val start = now.truncatedTo(ChronoUnit.HOURS)
        val frames = (0 until RainMap.HOURS_SHOWN).map { RainMapFrame(start.plusSeconds(it * 3600L), "v1/frames/demo_$it.png") }
        val manifest = RainMapManifest(
            schema = RainMap.SCHEMA, run = start, publishedAt = now, bounds = RainMap.coverage,
            attribution = "Örnek veri — gerçek tahmin değil", frames = frames,
        )
        RainMapContent(manifest, frames, frames.indices.map(::png))
    }

    private fun png(hour: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(384, 192, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (shower in 0 until 5) {
            val x = ((hour * 9 + shower * 83) % 420 - 40).toFloat()
            val y = (30 + (shower * 47) % 120).toFloat()
            paint.color = Color.argb(115, 79, 145, 245)
            canvas.drawOval(x, y, x + 90, y + 44, paint)
            paint.color = Color.argb(140, 61, 89, 224)
            canvas.drawOval(x + 24, y + 10, x + 62, y + 30, paint)
        }
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
        bitmap.recycle()
        return bytes.toByteArray()
    }
}
