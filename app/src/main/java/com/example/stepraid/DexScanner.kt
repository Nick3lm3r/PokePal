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
 * Reads a screen recording of the Pokemon GO Pokedex grid.
 * For every dex number found by OCR it looks at the tile area above the number.
 * Any sprite on the tile = caught; an empty tile with only the number = not caught.
 * This holds for the Regular and Mega dexes (checked on recordings). Color alone fails: pale sprites
 * such as Ralts or Mega Mewtwo have almost no saturated pixels, and the tile background can look colorful.
 *
 * The constants below are the tuning knobs if detection is off on your phone.
 */
object DexScanner {
    private const val STEP_MS = 250L          // time between sampled frames
    private const val COLUMNS = 4f            // tiles per row, used only when the spacing can't be measured
    private const val COLOR_MIN = 0.06f       // fraction of colorful pixels in the sprite area to count as caught
    private const val SAT_MIN = 0.35f         // pixel saturation that counts as colorful
    private const val CONTENT_MIN = 0.018f    // fraction of pixels unlike their row's background to count as a sprite.
                                              // Measured on a full 1025-entry recording: empty tiles <= 0.009 on every read,
                                              // sprites >= 0.031 (Tadbulb, the smallest), so 0.018 sits between them.
    private const val TOP_SKIP = 0.20f        // sprite area must be below the region card at the top
    private const val BOTTOM_SKIP = 0.16f     // number must be above the dex tabs and buttons at the bottom
    private const val MIN_READS = 2           // Shadow scan only: a number must be read in this many frames, which drops
                                              // OCR misreads. Mega and G-Max are filtered by valid numbers instead, and on
                                              // the Regular dex a dropped number would wrongly count as missing.
                                              // (A fast scroll can show a tile in only one usable frame: Melmetal on G-Max.)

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
    /**
     * [valid]: when given, only these dex numbers are accepted (the Pokémon that have a Mega or
     * Gigantamax form), so any other number read off the screen is ignored.
     * [contentCheck]: decide caught by "anything drawn on the tile" instead of by color.
     */
    suspend fun scan(
        ctx: Context, uri: Uri, fillGaps: Boolean = true,
        valid: Set<Int>? = null, contentCheck: Boolean = true,
        onProgress: (String) -> Unit
    ): Result =
        withContext(Dispatchers.Default) {
            val mmr = MediaMetadataRetriever()
            val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val votes = HashMap<Int, IntArray>() // number -> [colored, total]
            var frames = 0
            // One line per number read, for checking a scan against its video: cacheDir/dex-scan-debug.csv
            val log = StringBuilder("t_ms,num,left,top,right,bottom,pitch,frame_w,frame_h,score,result\n")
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
                    val nums = ArrayList<Pair<Int, Rect>>()
                    for (block in text.textBlocks) for (line in block.lines) for (el in line.elements) {
                        val num = Regex("^#?(\\d{3,4})$").find(el.text.trim())?.groupValues?.get(1)?.toIntOrNull()
                            ?: continue
                        val box = el.boundingBox ?: continue
                        if (num !in 1..1100) continue
                        if (valid != null && num !in valid) continue
                        nums += num to box
                    }
                    val pitch = tilePitch(nums.map { it.second }) ?: (bmp.width / COLUMNS)
                    for ((num, box) in nums) {
                        fun note(score: Float?, result: String) =
                            log.append("${t - STEP_MS},$num,${box.left},${box.top},${box.right},${box.bottom},$pitch,${bmp.width},${bmp.height},${score ?: ""},$result\n")
                        if (box.bottom > bmp.height * (1 - BOTTOM_SKIP)) { note(null, "skip_bottom"); continue }
                        val cx = box.centerX()
                        val sprite = Rect(
                            (cx - 0.30f * pitch).toInt(), (box.top - 0.60f * pitch).toInt(),
                            (cx + 0.30f * pitch).toInt(), (box.top - 0.12f * pitch).toInt()
                        )
                        if (sprite.top < bmp.height * TOP_SKIP) { note(null, "skip_top"); continue }
                        val frac = (if (contentCheck) contentFraction(bmp, sprite) else coloredFraction(bmp, sprite))
                        if (frac == null) { note(null, "skip_edge"); continue }
                        val v = votes.getOrPut(num) { IntArray(2) }
                        val hit = frac >= (if (contentCheck) CONTENT_MIN else COLOR_MIN)
                        if (hit) v[0]++
                        v[1]++
                        note(frac, if (hit) "sprite" else "empty")
                    }
                    if (bmp !== raw) raw.recycle()
                    bmp.recycle()
                    onProgress("Scanning ${t / 1000}s of ${durMs / 1000}s, ${votes.size} entries read")
                }
            } finally {
                runCatching { java.io.File(ctx.cacheDir, "dex-scan-debug.csv").writeText(log.toString()) }
                mmr.release()
                rec.close()
            }

            if (!fillGaps && valid == null) votes.entries.removeAll { it.value[1] < MIN_READS }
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

    /**
     * Horizontal distance between neighbouring tiles, from numbers on the same row:
     * the smallest gap between two numbers whose centers are at the same height. Null if no pair is found.
     */
    private fun tilePitch(boxes: List<Rect>): Float? {
        val gaps = ArrayList<Int>()
        for (a in boxes) {
            val g = boxes.filter { it !== a && Math.abs(it.centerY() - a.centerY()) < a.height() && it.centerX() > a.centerX() }
                .minOfOrNull { it.centerX() - a.centerX() } ?: continue
            gaps += g
        }
        if (gaps.isEmpty()) return null
        return gaps.sorted()[gaps.size / 2].toFloat()
    }

    /**
     * Fraction of pixels that differ clearly from the median color of their own row, or null if clipped.
     * Comparing per row removes the tile's vertical background gradient, which is what made empty tiles
     * score above zero when the whole area shared one background color.
     */
    private fun contentFraction(bmp: Bitmap, r: Rect): Float? {
        if (r.left < 0 || r.top < 0 || r.right > bmp.width || r.bottom > bmp.height || r.width() < 4 || r.height() < 4) return null
        val n = 30
        var differ = 0
        val row = IntArray(n)
        val ch = IntArray(n)
        for (j in 0 until n) {
            val y = r.top + (r.height() * (j + 0.5f) / n).toInt()
            for (i in 0 until n) row[i] = bmp.getPixel(r.left + (r.width() * (i + 0.5f) / n).toInt(), y)
            fun median(sh: Int): Int { for (i in 0 until n) ch[i] = (row[i] shr sh) and 0xFF; ch.sort(); return ch[n / 2] }
            val mr = median(16); val mg = median(8); val mb = median(0)
            for (px in row) {
                if (Math.abs(((px shr 16) and 0xFF) - mr) + Math.abs(((px shr 8) and 0xFF) - mg) + Math.abs((px and 0xFF) - mb) > 60) differ++
            }
        }
        return differ.toFloat() / (n * n)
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
