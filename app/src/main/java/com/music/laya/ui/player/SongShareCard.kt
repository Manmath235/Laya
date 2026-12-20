package com.music.laya.ui.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.music.laya.data.model.Song
import com.music.laya.ui.replay.Fonts
import com.music.laya.ui.replay.cacheForSharing
import com.music.laya.ui.replay.ellipsised
import com.music.laya.ui.replay.loadBitmap
import com.music.laya.ui.replay.paletteOf
import com.music.laya.ui.replay.sendIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CARD_W = 1080
private const val CARD_H = 1920
private const val INSTAGRAM = "com.instagram.android"

// The white card, in 1080 x 1920 pixels.
private const val PANEL_W = 754f
private const val PANEL_RADIUS = 58f
private const val PANEL_PAD = 34f
private const val COVER_RADIUS = 36f
private const val TEXT_INSET = 15f
private const val TITLE_SIZE = 64f
private const val TITLE_LINE = 76f

/**
 * A song as a 9:16 picture, the shape an Instagram story expects: a white card, centred on one solid
 * colour taken from the cover.
 *
 * The card holds the cover, the title in bold, the artist in grey, a hairline, and the Pulse mark.
 * The background is deliberately flat: a deep, saturated version of the cover's main colour, dark
 * enough that the white card stands out from it.
 */
internal suspend fun renderSongCard(context: Context, song: Song): Bitmap = withContext(Dispatchers.Default) {
    val type = Fonts(context)
    val cover = song.thumbnailUrl?.let { loadBitmap(context, it) }
    val bitmap = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(popBackground(paletteOf(cover)))

    val panelLeft = (CARD_W - PANEL_W) / 2f
    val inner = PANEL_W - PANEL_PAD * 2
    val textLeft = panelLeft + PANEL_PAD + TEXT_INSET
    val textWidth = inner - TEXT_INSET * 2

    val title = type.body(TITLE_SIZE, 0xFF0B0B0F.toInt(), bold = true)
    val titleLines = wrap(song.title, title, textWidth, 2)
    val artist = type.body(44f, 0xFF6E7178.toInt())
    val footer = type.body(38f, 0xFF6E7178.toInt(), bold = true)

    // Heights from the top of the card down: padding, cover, then the text block.
    val coverTop = PANEL_PAD
    val firstBaseline = coverTop + inner + 84f
    val artistBaseline = firstBaseline + (titleLines.size - 1) * TITLE_LINE + 62f
    val dividerY = artistBaseline + 38f
    val footerY = dividerY + 46f
    val panelH = footerY + 56f
    val top = (CARD_H - panelH) / 2f
    val panel = RectF(panelLeft, top, panelLeft + PANEL_W, top + panelH)

    // Soft shadow, then the card.
    canvas.drawRoundRect(
        RectF(panel.left, panel.top + 26f, panel.right, panel.bottom + 26f), PANEL_RADIUS, PANEL_RADIUS,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55000000
            maskFilter = BlurMaskFilter(56f, BlurMaskFilter.Blur.NORMAL)
        },
    )
    canvas.drawRoundRect(panel, PANEL_RADIUS, PANEL_RADIUS, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })

    drawCover(canvas, cover, song.title, panelLeft + PANEL_PAD, top + coverTop, inner)

    titleLines.forEachIndexed { i, line ->
        canvas.drawText(line, textLeft, top + firstBaseline + i * TITLE_LINE, title)
    }
    canvas.drawText(ellipsised(song.artist, artist, textWidth), textLeft, top + artistBaseline, artist)
    canvas.drawRect(textLeft, top + dividerY - 1f, textLeft + textWidth, top + dividerY + 1f, Paint().apply { color = 0x1F000000 })

    // Footer: the mark and the name.
    val markW = 60f
    canvas.drawPath(
        heartbeat(textLeft + markW / 2f, top + footerY, markW),
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.6f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = 0xFF6E7178.toInt()
        },
    )
    canvas.drawText("Pulse", textLeft + markW + 22f, top + footerY + 13f, footer)
    bitmap
}

/**
 * One flat colour for the backdrop: the most colourful of the cover's colours, deepened so a white
 * card stands out against it. A grey or black-and-white cover gets a deep charcoal instead.
 */
private fun popBackground(colors: List<Int>): Int {
    val hsl = FloatArray(3)
    var best = floatArrayOf(0f, 0f, 0.2f)
    var bestScore = -1f
    for (c in colors) {
        ColorUtils.colorToHSL(c, hsl)
        val score = hsl[1] * (1f - kotlin.math.abs(hsl[2] - 0.5f))
        if (score > bestScore) {
            bestScore = score
            best = hsl.copyOf()
        }
    }
    val neutral = best[1] < 0.15f
    best[1] = if (neutral) 0.05f else best[1].coerceIn(0.40f, 0.75f)
    best[2] = if (neutral) 0.14f else 0.22f
    return ColorUtils.HSLToColor(best)
}

/** The cover as a rounded square, cropped from the middle; a lettered tile where it never loaded. */
private fun drawCover(canvas: Canvas, bitmap: Bitmap?, fallback: String, x: Float, y: Float, size: Float) {
    val bounds = RectF(x, y, x + size, y + size)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    if (bitmap != null) {
        val scale = size / minOf(bitmap.width, bitmap.height).toFloat()
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(x - (bitmap.width * scale - size) / 2f, y - (bitmap.height * scale - size) / 2f)
        }
        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
    } else {
        val hue = (fallback.hashCode().toFloat() % 360f + 360f) % 360f
        paint.color = ColorUtils.HSLToColor(floatArrayOf(hue, 0.55f, 0.45f))
    }
    canvas.drawRoundRect(bounds, COVER_RADIUS, COVER_RADIUS, paint)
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
