package com.music.laya.ui.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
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
private const val PANEL_W = 880f
private const val PANEL_RADIUS = 64f
private const val PANEL_PAD = 40f
private const val COVER_RADIUS = 44f
private const val TEXT_INSET = 14f
private const val TITLE_SIZE = 72f
private const val TITLE_LINE = 80f
private const val PLAY_R = 48f

private const val INK = 0xFF0B0B0F.toInt()
private const val GREY = 0xFF6E7178.toInt()

/** The backgrounds offered before sharing. `null` stands for "match the cover" (see [contrastBackground]). */
internal val CARD_BACKGROUNDS: List<Int?> = listOf(
    null,
    0xFF0B0B0F.toInt(),
    0xFF14325A.toInt(),
    0xFF0A7F99.toInt(),
    0xFF4A2A8C.toInt(),
    0xFFD9DEE8.toInt(),
)

/**
 * A song as a 9:16 picture, the shape an Instagram story expects: a white card on one flat colour.
 *
 * [background] is that colour. Left null it is picked to *contrast* with the cover (see
 * [contrastBackground]), so the cover does not melt into it. The card is layered over two fainter
 * ghost cards, lit by a soft glow of the background colour, and carries the cover, the title in bold
 * with a play button, the artist, a hairline, and the Pulse mark beside a "Now playing" tag.
 */
internal suspend fun renderSongCard(context: Context, song: Song, background: Int? = null): Bitmap =
    withContext(Dispatchers.Default) {
        val type = Fonts(context)
        val cover = song.thumbnailUrl?.let { loadBitmap(context, it) }
        val bg = background ?: contrastBackground(cover)
        val accent = accentOf(bg)
        val bitmap = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = CARD_W / 2f

        // Flat colour, with a gentle light behind the card so it is not a dead slab.
        canvas.drawColor(bg)
        canvas.drawRect(0f, 0f, CARD_W.toFloat(), CARD_H.toFloat(), Paint().apply {
            shader = RadialGradient(
                cx, CARD_H / 2f, 980f,
                intArrayOf(lighten(bg, 0.10f), bg),
                null, Shader.TileMode.CLAMP,
            )
        })

        val panelLeft = (CARD_W - PANEL_W) / 2f
        val inner = PANEL_W - PANEL_PAD * 2
        val textLeft = panelLeft + PANEL_PAD + TEXT_INSET
        val textRight = panelLeft + PANEL_W - PANEL_PAD - TEXT_INSET
        val titleWidth = textRight - textLeft - PLAY_R * 2 - 36f

        val title = type.body(TITLE_SIZE, INK, bold = true)
        val titleLines = wrap(song.title, title, titleWidth, 2)
        val artist = type.body(48f, GREY)
        val footer = type.body(40f, GREY, bold = true)
        val tag = type.label(28f, accent, tracking = 0.16f)

        // Heights from the top of the card down.
        val firstBaseline = PANEL_PAD + inner + 104f
        val lastBaseline = firstBaseline + (titleLines.size - 1) * TITLE_LINE
        val artistBaseline = lastBaseline + 68f
        val dividerY = artistBaseline + 52f
        val footerY = dividerY + 66f
        val panelH = footerY + 72f
        val top = (CARD_H - panelH) / 2f
        val panel = RectF(panelLeft, top, panelLeft + PANEL_W, top + panelH)

        // Two fainter cards behind, peeking above, then the shadow and the card.
        listOf(1f to 0x2EFFFFFF, 2f to 0x1AFFFFFF).forEach { (n, alpha) ->
            val inset = 46f * n
            canvas.drawRoundRect(
                RectF(panel.left + inset, panel.top - 40f * n, panel.right - inset, panel.top + 200f),
                PANEL_RADIUS, PANEL_RADIUS,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha },
            )
        }
        canvas.drawRoundRect(
            RectF(panel.left + 10f, panel.top + 40f, panel.right - 10f, panel.bottom + 40f), PANEL_RADIUS, PANEL_RADIUS,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x73000000
                maskFilter = BlurMaskFilter(64f, BlurMaskFilter.Blur.NORMAL)
            },
        )
        canvas.drawRoundRect(panel, PANEL_RADIUS, PANEL_RADIUS, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, panel.top, 0f, panel.bottom,
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFF3F4F8.toInt()), null, Shader.TileMode.CLAMP,
            )
        })

        drawCover(canvas, cover, song.title, panelLeft + PANEL_PAD, top + PANEL_PAD, inner)

        // Title and artist, with the play button to their right.
        titleLines.forEachIndexed { i, line ->
            canvas.drawText(line, textLeft, top + firstBaseline + i * TITLE_LINE, title)
        }
        canvas.drawText(ellipsised(song.artist, artist, titleWidth), textLeft, top + artistBaseline, artist)
        val playCx = textRight - PLAY_R
        val playCy = top + (firstBaseline - 26f + artistBaseline - 16f) / 2f
        canvas.drawCircle(playCx, playCy + 8f, PLAY_R, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accent, 0x55)
            maskFilter = BlurMaskFilter(18f, BlurMaskFilter.Blur.NORMAL)
        })
        canvas.drawCircle(playCx, playCy, PLAY_R, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
        canvas.drawPath(
            Path().apply {
                moveTo(playCx - 12f, playCy - 22f)
                lineTo(playCx + 24f, playCy)
                lineTo(playCx - 12f, playCy + 22f)
                close()
            },
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE },
        )

        canvas.drawRect(textLeft, top + dividerY - 1f, textRight, top + dividerY + 1f, Paint().apply { color = 0x1A000000 })

        // Footer: the Pulse mark and name on the left, a "Now playing" tag with equaliser bars on the right.
        val markW = 64f
        canvas.drawPath(
            heartbeat(textLeft + markW / 2f, top + footerY, markW),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = GREY
            },
        )
        canvas.drawText("Pulse", textLeft + markW + 24f, top + footerY + 14f, footer)
        val bars = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeCap = Paint.Cap.ROUND; strokeWidth = 7f }
        listOf(0.5f, 1f, 0.7f, 0.9f).forEachIndexed { i, h ->
            val bx = textRight - 6f - (3 - i) * 16f
            canvas.drawLine(bx, top + footerY - 18f * h, bx, top + footerY + 18f * h, bars)
        }
        tag.textAlign = Paint.Align.RIGHT
        canvas.drawText("NOW PLAYING", textRight - 3 * 16f - 30f, top + footerY + 10f, tag)
        bitmap
    }

/**
 * A flat background that contrasts with the cover, so the two never read as one: a bright cover gets a
 * deep colour in the opposite hue, a dark cover gets a vivid, brighter one. A grey cover has no hue to
 * oppose, so it gets a fixed deep blue, or teal when it is dark.
 */
internal fun contrastBackground(cover: Bitmap?): Int {
    val palette = paletteOf(cover)
    val hsl = FloatArray(3)
    var vivid = floatArrayOf(0f, 0f, 0.5f)
    var bestScore = -1f
    for (c in palette) {
        ColorUtils.colorToHSL(c, hsl)
        val score = hsl[1] * (1f - kotlin.math.abs(hsl[2] - 0.5f))
        if (score > bestScore) {
            bestScore = score
            vivid = hsl.copyOf()
        }
    }
    val average = if (cover != null) {
        ColorUtils.colorToHSL(Bitmap.createScaledBitmap(cover, 1, 1, true).getPixel(0, 0), hsl)
        hsl[2]
    } else {
        0.4f
    }
    val bright = average > 0.5f
    val neutral = vivid[1] < 0.15f
    val hue = (vivid[0] + 180f) % 360f
    return when {
        bright && neutral -> ColorUtils.HSLToColor(floatArrayOf(215f, 0.45f, 0.14f))
        bright -> ColorUtils.HSLToColor(floatArrayOf(hue, 0.60f, 0.17f))
        neutral -> ColorUtils.HSLToColor(floatArrayOf(190f, 0.80f, 0.45f))
        else -> ColorUtils.HSLToColor(floatArrayOf(hue, 0.75f, 0.52f))
    }
}

/** The background's own hue, brightened, for the play button and the "Now playing" tag. */
private fun accentOf(bg: Int): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(bg, hsl)
    if (hsl[1] < 0.12f) return 0xFF0E9AB5.toInt()
    return ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1].coerceIn(0.6f, 0.85f), 0.46f))
}

private fun lighten(color: Int, by: Float): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color, hsl)
    hsl[2] = (hsl[2] + by).coerceAtMost(0.95f)
    return ColorUtils.HSLToColor(hsl)
}

private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

/** The cover as a rounded square, cropped from the middle; a lettered tile where it never loaded. */
private fun drawCover(canvas: Canvas, bitmap: Bitmap?, fallback: String, x: Float, y: Float, size: Float) {
    val bounds = RectF(x, y, x + size, y + size)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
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
    // A hairline, so a pale cover still has an edge against the white.
    canvas.drawRoundRect(bounds, COVER_RADIUS, COVER_RADIUS, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x1A000000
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
 * Draws [song]'s card on [background] (null: matched to the cover) and sends it. With
 * [toInstagramStory] it goes straight to Instagram's share screen (Your story, Close friends,
 * Message); if Instagram is not installed, or refuses, it falls back to the ordinary share list.
 * Returns false only if the picture could not be made.
 */
internal suspend fun shareSongCard(
    context: Context,
    song: Song,
    toInstagramStory: Boolean,
    background: Int? = null,
): Boolean {
    val bitmap = runCatching { renderSongCard(context, song, background) }.getOrNull() ?: return false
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
