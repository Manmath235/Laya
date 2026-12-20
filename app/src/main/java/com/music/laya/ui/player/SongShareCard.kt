package com.music.laya.ui.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.music.laya.data.model.Song
import com.music.laya.ui.replay.Fonts
import com.music.laya.ui.replay.cacheForSharing
import com.music.laya.ui.replay.drawArtwork
import com.music.laya.ui.replay.drawBackdrop
import com.music.laya.ui.replay.drawLogo
import com.music.laya.ui.replay.ellipsised
import com.music.laya.ui.replay.loadBitmap
import com.music.laya.ui.replay.sendIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CARD_W = 1080
private const val CARD_H = 1920
private const val INSTAGRAM = "com.instagram.android"

/**
 * A song as a 9:16 picture, the shape an Instagram story expects: the cover on a blurred backdrop of
 * its own colours, then title, artist and the app's mark. Drawn with the same helpers as the lyrics
 * card and the Replay poster, so it looks like them.
 */
internal suspend fun renderSongCard(context: Context, song: Song): Bitmap = withContext(Dispatchers.Default) {
    val type = Fonts(context)
    val cover = song.thumbnailUrl?.let { loadBitmap(context, it) }
    val bitmap = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawBackdrop(canvas, cover, 0f, CARD_H.toFloat())

    val size = 800f
    val x = (CARD_W - size) / 2f
    val y = 400f
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66000000
        maskFilter = BlurMaskFilter(60f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawRoundRect(RectF(x, y + 30f, x + size, y + size + 30f), 48f, 48f, shadow)
    drawArtwork(canvas, cover, song.title, x, y, size, false)

    val title = type.heading(64f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
    val artist = type.body(44f, 0xE6FFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER }
    canvas.drawText(ellipsised(song.title, title, 900f), CARD_W / 2f, y + size + 130f, title)
    canvas.drawText(ellipsised(song.artist, artist, 900f), CARD_W / 2f, y + size + 200f, artist)

    val label = type.label(34f, 0xB3FFFFFF.toInt()).apply { textAlign = Paint.Align.LEFT }
    canvas.drawText("PULSE", 90f, CARD_H - 100f, label)
    drawLogo(canvas, context, CARD_W - 90f, CARD_H - 100f)
    bitmap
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
