package com.example.stepraid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads a screen recording of the Pokemon GO Pokedex grid (3 columns).
 * For every dex number found by OCR it looks at the sprite above the number:
 * colorful sprite = caught, gray silhouette = not caught.
 *
 * The constants below are the tuning knobs if detection is off on your phone.
 */
object DexScanner {
    private const val STEP_MS = 250L          // time between sampled frames
    private const val COLUMNS = 3f            // tiles per row
    private const val COLOR_MIN = 0.06f       // fraction of colorful pixels in the sprite area to count as caught
    private const val SAT_MIN = 0.35f         // pixel saturation that counts as colorful
    private const val TOP_SKIP = 0.14f        // ignore OCR text in the header area
    private const val BOTTOM_SKIP = 0.06f     // ignore OCR text in the nav bar area

    data class Result(
        val frames: Int,
        val read: Int,
        val caught: Set<Int>,
        val missing: Set<Int>,
        val unread: Set<Int>,
        val low: Int,
        val high: Int
    )

    /**
     * [fillGaps]: true for the regular dex, where every number between the lowest and highest seen exists,
     * so numbers never read are counted as missing. False for the Mega and Gigantamax dexes, which skip
     * numbers: only tiles actually seen gray count as missing.
     */
    suspend fun scan(ctx: Context, uri: Uri, fillGaps: Boolean = true, onProgress: (String) -> Unit): Result =
        withContext(Dispatchers.Default) {
            val mmr = MediaMetadataRetriever()
            val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val votes = HashMap<Int, IntArray>() // number -> [colored, total]
            var frames = 0
            try {
                mmr.setDataSource(ctx, uri)
                val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                var t = 0L
                while (t < durMs) {
                    val raw = mmr.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                    t += STEP_MS
                    if (raw == null) continue
                    val bmp = if (raw.width > 1080)
                        Bitmap.createScaledBitmap(raw, 1080, raw.height * 1080 / raw.width, true) else raw
                    frames++
                    val text = Tasks.await(rec.process(InputImage.fromBitmap(bmp, 0)))
                    val tileW = bmp.width / COLUMNS
                    for (block in text.textBlocks) for (line in block.lines) for (el in line.elements) {
                        val num = Regex("^#?(\\d{3,4})$").find(el.text.trim())?.groupValues?.get(1)?.toIntOrNull()
                            ?: continue
                        val box = el.boundingBox ?: continue
                        if (num !in 1..1100) continue
                        if (box.centerY() < bmp.height * TOP_SKIP || box.centerY() > bmp.height * (1 - BOTTOM_SKIP)) continue
                        val cx = box.centerX()
                        val sprite = Rect(
                            (cx - 0.4f * tileW).toInt(), (box.top - 0.85f * tileW).toInt(),
                            (cx + 0.4f * tileW).toInt(), (box.top - 0.10f * tileW).toInt()
                        )
                        val frac = coloredFraction(bmp, sprite) ?: continue
                        val v = votes.getOrPut(num) { IntArray(2) }
                        if (frac >= COLOR_MIN) v[0]++
                        v[1]++
                    }
                    if (bmp !== raw) raw.recycle()
                    bmp.recycle()
                    onProgress("Scanning ${t / 1000}s of ${durMs / 1000}s, ${votes.size} entries read")
                }
            } finally {
                mmr.release()
                rec.close()
            }

            if (votes.isEmpty()) return@withContext Result(frames, 0, emptySet(), emptySet(), emptySet(), 0, 0)
            val low = votes.keys.min()
            val high = votes.keys.max()
            val caught = votes.filter { it.value[0] * 2 >= it.value[1] }.keys
            val unread = if (fillGaps) (low..high).filter { it !in votes }.toSet() else emptySet()
            // Regular dex: not caught, or never read in the observed range, both go on the watchlist.
            // Mega / Gigantamax: only tiles seen and not caught.
            val missing = if (fillGaps) (low..high).filter { it !in caught }.toSet()
                          else votes.keys.filter { it !in caught }.toSet()
            Result(frames, votes.size, caught, missing, unread, low, high)
        }

    /** Fraction of colorful pixels in the rect, or null if the rect is clipped by the screen edge. */
    private fun coloredFraction(bmp: Bitmap, r: Rect): Float? {
        if (r.left < 0 || r.top < 0 || r.right > bmp.width || r.bottom > bmp.height) return null
        val hsv = FloatArray(3)
        var colored = 0
        var total = 0
        val n = 30
        for (i in 0 until n) for (j in 0 until n) {
            val x = r.left + (r.width() * (i + 0.5f) / n).toInt()
            val y = r.top + (r.height() * (j + 0.5f) / n).toInt()
            Color.colorToHSV(bmp.getPixel(x, y), hsv)
            if (hsv[1] > SAT_MIN && hsv[2] > 0.25f) colored++
            total++
        }
        return colored.toFloat() / total
    }
}
