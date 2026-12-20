package com.music.laya.ui.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import com.music.laya.data.model.Song
import com.music.laya.ui.replay.Fonts
import com.music.laya.ui.replay.cacheForSharing
import com.music.laya.ui.replay.drawArtwork
import com.music.laya.ui.replay.drawBackdrop
import com.music.laya.ui.replay.ellipsised
import com.music.laya.ui.replay.loadBitmap
import com.music.laya.ui.replay.paletteOf
import com.music.laya.ui.replay.sendIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CARD_W = 1080
private const val CARD_H = 1920
private const val INSTAGRAM = "com.instagram.android"

/**
 * A song as a 9:16 picture, the shape an Instagram story expects.
 *
 * The cover's own colours fill the whole frame, blurred and darkened. The cover sits in the middle as
 * a rounded square on a glow of its brightest colour, with a vinyl record sliding out from behind it.
 * Below: the title in wide, light type and the artist under it. The Pulse mark is at the top beside
 * the name, and again between two hairlines at the foot.
 */
internal suspend fun renderSongCard(context: Context, song: Song): Bitmap = withContext(Dispatchers.Default) {
    val type = Fonts(context)
    val cover = song.thumbnailUrl?.let { loadBitmap(context, it) }
    val accent = glowColour(paletteOf(cover))
    val w = CARD_W.toFloat()
    val h = CARD_H.toFloat()
    val bitmap = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = w / 2f

    // Backdrop: the palette's soft blobs, then the cover itself blurred right down, then a dark veil
    // that is deepest at the top and foot where the type sits.
    drawBackdrop(canvas, cover, 0f, h)
    if (cover != null) {
        val tiny = Bitmap.createScaledBitmap(cover, 18, 32, true)
        val soft = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 150 }
        canvas.drawBitmap(tiny, null, RectF(-40f, -40f, w + 40f, h + 40f), soft)
    }
    canvas.drawRect(0f, 0f, w, h, Paint().apply {
        shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xCC000A14.toInt(), 0x55000A14, 0x33000A14, 0x99000A14.toInt(), 0xE6000A14.toInt()),
            floatArrayOf(0f, 0.25f, 0.5f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
    })

    // Top: the mark, a hairline, and the name.
    val nameP = type.body(40f, 0xE6FFFFFF.toInt()).apply { letterSpacing = 0.4f }
    val nameW = nameP.measureText("Pulse")
    val markW = 110f
    val gap = 34f
    val rowW = markW + gap + 2f + gap + nameW
    val rowX = cx - rowW / 2f
    val rowY = 190f
    canvas.drawPath(heartbeat(rowX + markW / 2f, rowY, markW), thin(5f, Color.WHITE))
    canvas.drawRect(rowX + markW + gap, rowY - 36f, rowX + markW + gap + 2f, rowY + 36f, Paint().apply { color = 0x66FFFFFF })
    canvas.drawText("Pulse", rowX + markW + gap + 2f + gap, rowY + 14f, nameP)

    // Cover, glow and record.
    val size = 640f
    val coverCx = cx - 17f
    val x = coverCx - size / 2f
    val y = 540f
    val coverRect = RectF(x, y, x + size, y + size)
    val discR = size * 0.42f
    val discCx = coverCx + size * 0.34f
    val discCy = y + size * 0.52f

    // Glow: a wide soft one under everything, and a tighter bright one hugging the edges.
    canvas.drawOval(
        RectF(coverCx - 520f, y + size - 40f, coverCx + 520f, y + size + 300f),
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                coverCx, y + size + 110f, 520f,
                intArrayOf(withAlpha(accent, 0x88), withAlpha(accent, 0x00)),
                null, Shader.TileMode.CLAMP,
            )
        },
    )
    canvas.drawRoundRect(
        RectF(x - 24f, y - 24f, discCx + discR + 24f, y + size + 24f), 110f, 110f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accent, 0xCC)
            maskFilter = BlurMaskFilter(70f, BlurMaskFilter.Blur.NORMAL)
        },
    )
    drawRecord(canvas, discCx, discCy, discR, accent)
    // The cover's shadow falls across the record.
    canvas.drawRoundRect(
        RectF(x + 6f, y + 18f, x + size + 6f, y + size + 18f), size * 0.1f, size * 0.1f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99000000.toInt()
            maskFilter = BlurMaskFilter(36f, BlurMaskFilter.Blur.NORMAL)
        },
    )
    drawArtwork(canvas, cover, song.title, x, y, size, false)
    canvas.drawRoundRect(coverRect, size * 0.1f, size * 0.1f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0x55FFFFFF
    })

    // Title (up to two lines) in wide, light type; the artist quieter beneath.
    var titleSize = 78f
    val title = type.body(titleSize, Color.WHITE).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.14f }
    var lines = wrap(song.title, title, 920f, 2)
    while (titleSize > 52f && lines.any { title.measureText(it) > 920f }) {
        titleSize -= 4f
        title.textSize = titleSize
        lines = wrap(song.title, title, 920f, 2)
    }
    var baseline = y + size + 210f
    lines.forEach {
        canvas.drawText(it, cx, baseline, title)
        baseline += titleSize * 1.2f
    }
    val artist = type.body(42f, 0xB3FFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.22f }
    canvas.drawText(ellipsised(song.artist, artist, 900f), cx, baseline + 18f, artist)

    // Foot: the mark between two hairlines.
    val footY = 1760f
    val hair = Paint().apply { color = 0x66FFFFFF }
    canvas.drawRect(cx - 300f, footY - 1f, cx - 80f, footY + 1f, hair)
    canvas.drawRect(cx + 80f, footY - 1f, cx + 300f, footY + 1f, hair)
    canvas.drawPath(heartbeat(cx, footY, 96f), thin(5f, Color.WHITE))
    bitmap
}

/** The brightest, most colourful of [colors]: the one a glow should be made of. */
private fun glowColour(colors: List<Int>): Int = colors.maxByOrNull {
    val hsv = FloatArray(3)
    Color.colorToHSV(it, hsv)
    hsv[1] * hsv[2]
} ?: 0xFFFF9A3C.toInt()

private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

private fun thin(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
    this.color = color
}

/** A vinyl record: black, with fine grooves, a soft sheen and a rim of the glow's colour. */
private fun drawRecord(canvas: Canvas, cx: Float, cy: Float, r: Float, accent: Int) {
    canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            cx, cy, r,
            intArrayOf(0xFF1C1C20.toInt(), 0xFF0B0B0E.toInt(), 0xFF000000.toInt()),
            floatArrayOf(0f, 0.8f, 1f), Shader.TileMode.CLAMP,
        )
    })
    val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
        color = 0x22FFFFFF
    }
    var rr = r * 0.34f
    while (rr < r * 0.97f) {
        canvas.drawCircle(cx, cy, rr, groove)
        rr += 7f
    }
    // Two light wedges across the grooves, as a record catches the light.
    canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = SweepGradient(
            cx, cy,
            intArrayOf(0x00FFFFFF, 0x33FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x26FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.08f, 0.2f, 0.5f, 0.58f, 0.7f),
        )
    })
    canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = withAlpha(accent, 0x99)
    })
}

/** The Pulse heartbeat (the launcher icon's line), [width] wide and centred on [cx], [cy]. */
private fun heartbeat(cx: Float, cy: Float, width: Float): Path {
    val pts = listOf(292f to 524f, 402f to 524f, 452f to 404f, 540f to 664f, 606f to 452f, 640f to 524f, 732f to 524f)
    val s = width / 440f
    return Path().apply {
        pts.forEachIndexed { i, (px, py) ->
            val dx = cx + (px - 512f) * s
            val dy = cy + (py - 534f) * s
            if (i == 0) moveTo(dx, dy) else lineTo(dx, dy)
        }
    }
}

/** [text] broken at spaces into at most [maxLines] lines of [width]; the last one is trimmed with an ellipsis. */
private fun wrap(text: String, paint: Paint, width: Float, maxLines: Int): List<String> {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return listOf("")
    val lines = mutableListOf<String>()
    var current = ""
    for ((i, word) in words.withIndex()) {
        val next = if (current.isEmpty()) word else "$current $word"
        if (paint.measureText(next) <= width || current.isEmpty()) {
            current = next
        } else {
            lines += current
            current = word
            if (lines.size == maxLines - 1) {
                current = words.drop(i).joinToString(" ")
                break
            }
        }
    }
    lines += current
    return lines.map { ellipsised(it, paint, width) }.take(maxLines)
}

/**
 * Draws [song]'s card and sends it. With [toInstagramStory] it goes straight to Instagram's share
 * screen (Your story, Close friends, Message); if Instagram is not installed, or refuses, it falls
 * back to the ordinary share list. Returns false only if the picture could not be made.
 */
internal suspend fun shareSongCard(context: Context, song: Song, toInstagramStory: Boolean): Boolean {
    val bitmap = runCatching { renderSongCard(context, song) }.getOrNull() ?: return false
    val uri = cacheForSharing(context, bitmap, "song-card.png") ?: return false
    if (toInstagramStory) {
        val direct = sendIntent(uri).setPackage(INSTAGRAM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(direct)
            return true
        } catch (_: ActivityNotFoundException) {
            // Not installed: the share list below still works.
        } catch (_: SecurityException) {
        }
    }
    val send = sendIntent(uri)
        .putExtra(Intent.EXTRA_TEXT, "https://music.youtube.com/watch?v=${song.videoId}")
        .putExtra(Intent.EXTRA_TITLE, song.title)
    context.startActivity(Intent.createChooser(send, song.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    return true
}
