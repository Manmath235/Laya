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
import android.graphics.RectF
import android.graphics.Shader
import com.music.laya.data.model.Song
import com.music.laya.ui.replay.Fonts
import com.music.laya.ui.replay.LOGO_H
import com.music.laya.ui.replay.LOGO_W
import com.music.laya.ui.replay.cacheForSharing
import com.music.laya.ui.replay.drawArtwork
import com.music.laya.ui.replay.drawBackdrop
import com.music.laya.ui.replay.drawLogo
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
 * Top to bottom: a "Now playing" pill with equaliser bars, the cover large on a glow of its own
 * colour, the title (up to two lines) and artist, a faint heartbeat line (the app's mark, drawn
 * across the card) and a "Listen on Pulse" pill. Drawn with the same helpers as the lyrics card
 * and the Replay poster, so the three look related.
 */
internal suspend fun renderSongCard(context: Context, song: Song): Bitmap = withContext(Dispatchers.Default) {
    val type = Fonts(context)
    val cover = song.thumbnailUrl?.let { loadBitmap(context, it) }
    val colors = paletteOf(cover)
    val accent = colors.first()
    val bitmap = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = CARD_W / 2f

    drawBackdrop(canvas, cover, 0f, CARD_H.toFloat())
    // A darker top and foot, so white type stays readable on any cover.
    val veil = Paint().apply {
        shader = LinearGradient(
            0f, 0f, 0f, CARD_H.toFloat(),
            intArrayOf(0x66000000, 0x00000000, 0x00000000, 0x8C000000.toInt()),
            floatArrayOf(0f, 0.28f, 0.6f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, CARD_W.toFloat(), CARD_H.toFloat(), veil)

    // "Now playing" pill.
    val pillLabel = type.label(32f, Color.WHITE, tracking = 0.18f)
    val labelText = "NOW PLAYING"
    val labelW = pillLabel.measureText(labelText)
    val pillW = 56f + 70f + labelW + 56f
    val pill = RectF(cx - pillW / 2f, 150f, cx + pillW / 2f, 238f)
    glass(canvas, pill, 44f)
    val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND; strokeWidth = 9f }
    val barsX = pill.left + 56f
    listOf(0.45f, 1f, 0.65f, 0.85f).forEachIndexed { i, h ->
        val bx = barsX + i * 18f
        val half = 26f * h
        canvas.drawLine(bx, pill.centerY() - half, bx, pill.centerY() + half, barPaint)
    }
    canvas.drawText(labelText, barsX + 70f, pill.centerY() + 11f, pillLabel)

    // The cover, on a glow of its own colour.
    val size = 860f
    val x = cx - size / 2f
    val y = 320f
    val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (accent and 0x00FFFFFF) or 0xB3000000.toInt()
        maskFilter = BlurMaskFilter(110f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawRoundRect(RectF(x - 10f, y + 30f, x + size + 10f, y + size + 70f), 70f, 70f, glow)
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66000000
        maskFilter = BlurMaskFilter(40f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawRoundRect(RectF(x, y + 20f, x + size, y + size + 20f), 56f, 56f, shadow)
    drawArtwork(canvas, cover, song.title, x, y, size, false)
    val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0x40FFFFFF
    }
    canvas.drawRoundRect(RectF(x, y, x + size, y + size), 56f, 56f, rim)

    // Title (up to two lines) and artist, centred.
    val title = type.heading(76f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
    val artist = type.body(46f, 0xE6FFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER }
    val lines = wrap(song.title, title, 900f, 2)
    var baseline = y + size + 150f
    lines.forEach {
        canvas.drawText(it, cx, baseline, title)
        baseline += 90f
    }
    canvas.drawText(ellipsised(song.artist, artist, 900f), cx, baseline + 4f, artist)

    // The app's heartbeat, faint, across the card.
    val beatY = (baseline + 4f + 1700f) / 2f
    canvas.drawPath(heartbeat(cx, beatY, 760f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 12f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        shader = LinearGradient(
            cx - 380f, 0f, cx + 380f, 0f,
            intArrayOf(0x00FFFFFF, 0x8CFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    })

    // Footer pill: the mark and "Listen on Pulse".
    val cta = type.body(38f, Color.WHITE, bold = true)
    val ctaText = "Listen on Pulse"
    val ctaW = cta.measureText(ctaText)
    val footW = 56f + LOGO_W + 28f + ctaW + 56f
    val foot = RectF(cx - footW / 2f, 1716f, cx + footW / 2f, 1816f)
    glass(canvas, foot, 50f)
    drawLogo(canvas, context, foot.left + 56f + LOGO_W, foot.centerY() + LOGO_H / 2f)
    canvas.drawText(ctaText, foot.left + 56f + LOGO_W + 28f, foot.centerY() + 13f, cta)
    bitmap
}

/** A frosted-glass pill: a light fill and a hairline rim, as on the lyrics card. */
private fun glass(canvas: Canvas, rect: RectF, radius: Float) {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2EFFFFFF }
    canvas.drawRoundRect(rect, radius, radius, fill)
    val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x40FFFFFF
    }
    canvas.drawRoundRect(rect, radius, radius, rim)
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
