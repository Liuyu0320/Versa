package com.versa.mobile.cast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.versa.mobile.core.ReadChapter
import com.versa.mobile.ui.ReaderTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Exports Fanqie novel chapters into universal DLNA-compatible media assets:
 * 1. Crisp 1920x1080 JPEG reading page (works 100% offline on every TV)
 * 2. Offline Android TextToSpeech WAV audiobook track (listen to novels on TV!)
 */
object FanqieCastExporter {

    /**
     * Renders the current chapter starting from [startParagraph] onto a 1920x1080
     * high-contrast TV reading page JPEG matching the user's [theme].
     */
    fun renderChapterPageJpeg(
        bookTitle: String,
        chapter: ReadChapter,
        startParagraph: Int,
        theme: ReaderTheme,
    ): ByteArray {
        val width = 1920
        val height = 1080
        val padX = 128
        val contentWidth = width - padX * 2
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(theme.bgHex.toInt())

            val ink = theme.inkHex.toInt()
            val dim = theme.dimHex.toInt()

            val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = dim
                textSize = 30f
                typeface = Typeface.SANS_SERIF
            }
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink
                textSize = 48f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink
                textSize = 38f
                typeface = Typeface.SANS_SERIF
            }

            // Header bar
            val header = listOf(bookTitle.ifBlank { chapter.bookTitle }, chapter.title)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            canvas.drawText(header.take(54), padX.toFloat(), 74f, headerPaint)
            val dividerPaint = Paint().apply {
                color = dim
                alpha = 70
                strokeWidth = 2f
            }
            canvas.drawLine(padX.toFloat(), 96f, (width - padX).toFloat(), 96f, dividerPaint)

            var y = 126f
            val bottomLimit = height - 96f

            if (startParagraph <= 0 && chapter.title.isNotBlank()) {
                val tl = StaticLayout.Builder.obtain(chapter.title, 0, chapter.title.length, titlePaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(10f, 1.15f)
                    .build()
                canvas.save()
                canvas.translate(padX.toFloat(), y)
                tl.draw(canvas)
                canvas.restore()
                y += tl.height + 28f
            }

            val startIdx = startParagraph.coerceIn(0, chapter.paragraphs.lastIndex.coerceAtLeast(0))
            for (i in startIdx until chapter.paragraphs.size) {
                val para = "\u3000\u3000" + chapter.paragraphs[i].trim()
                if (para.isBlank()) continue
                val sl = StaticLayout.Builder.obtain(para, 0, para.length, bodyPaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(14f, 1.28f)
                    .build()
                if (y + sl.height > bottomLimit) {
                    // Draw partial visible lines if this is the first paragraph on the page
                    if (i == startIdx) {
                        canvas.save()
                        canvas.clipRect(padX.toFloat(), y, (width - padX).toFloat(), bottomLimit)
                        canvas.translate(padX.toFloat(), y)
                        sl.draw(canvas)
                        canvas.restore()
                    }
                    break
                }
                canvas.save()
                canvas.translate(padX.toFloat(), y)
                sl.draw(canvas)
                canvas.restore()
                y += sl.height + 24f
            }

            // Footer
            val footerLeft = "第 ${chapter.index + 1} / ${chapter.total.coerceAtLeast(1)} 章"
            val footerRight = "Versa 电视大字阅读"
            canvas.drawText(footerLeft, padX.toFloat(), height - 42f, headerPaint)
            val rightW = headerPaint.measureText(footerRight)
            canvas.drawText(footerRight, width - padX - rightW, height - 42f, headerPaint)

            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
            return out.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Synthesizes [chapter] text into a WAV audio track using Android's system
     * TextToSpeech engine. Throws an informative exception if no Chinese TTS
     * voice is installed on the phone.
     */
    suspend fun synthesizeChapterWav(
        context: Context,
        chapter: ReadChapter,
        startParagraph: Int,
    ): ByteArray = withContext(Dispatchers.IO) {
        val text = buildTtsSpeakText(
            chapterTitle = chapter.title,
            paragraphs = chapter.paragraphs.drop(startParagraph.coerceAtLeast(0)),
            maxChars = 3500,
        )
        require(text.isNotBlank()) { "当前章节没有可朗读的文字" }

        val outFile = File(context.cacheDir, "versa-tts-${UUID.randomUUID()}.wav")
        val initDone = CompletableDeferred<Int>()
        var tts: TextToSpeech? = null
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                initDone.complete(status)
            }
            val initStatus = withTimeout(8_000) { initDone.await() }
            if (initStatus != TextToSpeech.SUCCESS) {
                error("手机未启用系统语音引擎（TTS），建议改用「大字画面投屏」")
            }
            val engine = tts
            val langRes = engine.setLanguage(Locale.SIMPLIFIED_CHINESE)
            if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                val fallback = engine.setLanguage(Locale.CHINESE)
                if (fallback == TextToSpeech.LANG_MISSING_DATA || fallback == TextToSpeech.LANG_NOT_SUPPORTED) {
                    error("系统语音引擎缺少中文语音包，建议改用「大字画面投屏」")
                }
            }

            val synthDone = CompletableDeferred<Unit>()
            val uttId = "versa-cast-${UUID.randomUUID()}"
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == uttId) synthDone.complete(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == uttId) synthDone.completeExceptionally(IllegalStateException("语音合成失败"))
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == uttId) synthDone.completeExceptionally(IllegalStateException("语音合成失败（错误码 $errorCode）"))
                }
            })

            val maxLen = TextToSpeech.getMaxSpeechInputLength().coerceIn(500, 3800)
            val safeText = text.take(maxLen)
            val res = engine.synthesizeToFile(safeText, Bundle(), outFile, uttId)
            if (res != TextToSpeech.SUCCESS) {
                error("无法启动语音合成，建议改用「大字画面投屏」")
            }
            withTimeout(25_000) { synthDone.await() }
            if (!outFile.exists() || outFile.length() < 44L) {
                error("生成的语音文件为空，建议改用「大字画面投屏」")
            }
            outFile.readBytes()
        } finally {
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            runCatching { outFile.delete() }
        }
    }
}
