package ir.tejarat.callcopilot

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

class PersianVoskEngine(private val context: Context) {
    interface Events {
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
        fun onAudioStarted() {}
        fun onAudioLevel(rms: Int, peak: Int, totalFrames: Long) {}
    }

    private val prepareExecutor = Executors.newSingleThreadExecutor()
    private val audioExecutor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var model: Model? = null
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var recognizer: Recognizer? = null
    private val capturing = AtomicBoolean(false)

    fun prepare(onProgress: (String) -> Unit, onReady: () -> Unit, onError: (String) -> Unit) {
        if (model != null) { main.post(onReady); return }
        prepareExecutor.execute {
            try {
                val root = File(context.filesDir, "vosk-fa-model")
                val modelDir = File(root, "vosk-model-small-fa-0.42")
                if (!File(modelDir, "am/final.mdl").exists()) {
                    root.mkdirs()
                    val archive = File(root, "model-fa.zip")
                    if (!archive.exists() || archive.length() < 45_000_000L) {
                        main.post { onProgress("دریافت مدل فارسی آفلاین (حدود ۵۳ مگابایت)…") }
                        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 20000
                            readTimeout = 60000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "TejaratCallCopilot/1.0")
                        }
                        try {
                            connection.connect()
                            if (connection.responseCode !in 200..299) throw Exception("خطای دریافت مدل: HTTP ${connection.responseCode}")
                            connection.inputStream.use { input ->
                                FileOutputStream(archive).use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    var total = 0L
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        output.write(buffer, 0, count)
                                        total += count
                                        if (total % (2L * 1024 * 1024) < buffer.size) {
                                            val mb = total / (1024 * 1024)
                                            main.post { onProgress("دریافت مدل فارسی: $mb مگابایت…") }
                                        }
                                    }
                                }
                            }
                        } finally { connection.disconnect() }
                    }
                    main.post { onProgress("استخراج و آماده‌سازی مدل فارسی…") }
                    val temp = File(root, "extracting").apply { deleteRecursively(); mkdirs() }
                    java.util.zip.ZipInputStream(BufferedInputStream(archive.inputStream())).use { zip ->
                        var entry = zip.nextEntry
                        val canonicalRoot = temp.canonicalPath + File.separator
                        while (entry != null) {
                            val output = File(temp, entry.name)
                            if (!output.canonicalPath.startsWith(canonicalRoot)) throw SecurityException("مسیر نامعتبر در فایل مدل")
                            if (entry.isDirectory) output.mkdirs() else {
                                output.parentFile?.mkdirs()
                                FileOutputStream(output).use { out -> zip.copyTo(out) }
                            }
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                    }
                    val extracted = File(temp, "vosk-model-small-fa-0.42")
                    if (!File(extracted, "am/final.mdl").exists()) throw Exception("فایل مدل فارسی ناقص یا نامعتبر است.")
                    if (modelDir.exists()) modelDir.deleteRecursively()
                    if (!extracted.renameTo(modelDir)) throw Exception("ذخیره مدل در حافظه گوشی ناموفق بود.")
                    temp.deleteRecursively()
                    archive.delete()
                }
                main.post { onProgress("مدل روی گوشی استخراج شد؛ در حال بارگذاری کتابخانه تشخیص گفتار…") }
                // Native Vosk initialization can fail with LinkageError, not only Exception.
                // Surface both kinds of failures instead of leaving the UI on the initial status.
                val loadedModel = Model(modelDir.absolutePath)
                model = loadedModel
                main.post(onReady)
            } catch (t: Throwable) {
                val detail = t.localizedMessage?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                main.post { onError("آماده‌سازی موتور فارسی ناموفق بود (${t.javaClass.simpleName}): $detail") }
            }
        }
    }

    fun testMicrophone(onResult: (String) -> Unit) {
        audioExecutor.execute {
            var testRecorder: AudioRecord? = null
            try {
                if (capturing.get()) throw IllegalStateException("ابتدا شنیدن زنده را متوقف کنید.")
                val rates = intArrayOf(16000, 44100, 48000)
                var selectedRate = 0
                var minBytes = 0
                for (rate in rates) {
                    val size = AudioRecord.getMinBufferSize(
                        rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                    )
                    if (size > 0) { selectedRate = rate; minBytes = size; break }
                }
                if (selectedRate == 0) throw IllegalStateException("این گوشی هیچ‌یک از نرخ‌های نمونه‌برداری ۱۶، ۴۴٫۱ یا ۴۸ کیلوهرتز را برای میکروفون نپذیرفت.")
                val bufferBytes = maxOf(minBytes * 2, 8192)
                testRecorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC, selectedRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes
                )
                if (testRecorder.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioRecord ساخته شد اما مقداردهی اولیه نشد؛ state=${testRecorder.state}, rate=$selectedRate")
                }
                testRecorder.startRecording()
                if (testRecorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("startRecording اجرا شد اما ضبط فعال نشد؛ recordingState=${testRecorder.recordingState}")
                }
                val buffer = ShortArray(maxOf(bufferBytes / 2, 2048))
                var frames = 0L
                var peak = 0
                var sumSquares = 0.0
                val started = System.currentTimeMillis()
                while (System.currentTimeMillis() - started < 2500) {
                    val n = testRecorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                    if (n < 0) throw IllegalStateException("AudioRecord.read خطا داد: $n")
                    for (i in 0 until n) {
                        val v = buffer[i].toInt()
                        peak = maxOf(peak, kotlin.math.abs(v))
                        sumSquares += v.toDouble() * v.toDouble()
                    }
                    frames += n
                }
                val rms = if (frames > 0) sqrt(sumSquares / frames).toInt() else 0
                val result = "آزمایش مستقل میکروفون: ضبط فعال شد؛ نرخ=$selectedRate Hz، نمونه=$frames، RMS=$rms، قله=$peak."
                main.post { onResult(result) }
            } catch (e: Exception) {
                val result = "آزمایش مستقل میکروفون ناموفق: ${e.localizedMessage ?: e.javaClass.simpleName}"
                main.post { onResult(result) }
            } finally {
                try { testRecorder?.stop() } catch (_: Exception) {}
                try { testRecorder?.release() } catch (_: Exception) {}
            }
        }
    }

    fun start(events: Events) {
        val loaded = model ?: run { events.onError("مدل فارسی هنوز آماده نیست."); return }
        if (capturing.get()) return
        audioExecutor.execute {
            var localRecorder: AudioRecord? = null
            var localRecognizer: Recognizer? = null
            try {
                val sampleRate = 16000
                val minBytes = AudioRecord.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBytes <= 0) throw IllegalStateException("اندازه بافر میکروفون نامعتبر است: $minBytes")
                val bufferBytes = maxOf(minBytes * 2, 8192)
                localRecorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
                if (localRecorder.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioRecord مقداردهی اولیه نشد؛ وضعیت=${localRecorder.state}")
                }
                localRecognizer = Recognizer(loaded, sampleRate.toFloat())
                recorder = localRecorder
                recognizer = localRecognizer
                localRecorder.startRecording()
                if (localRecorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("ضبط میکروفون شروع نشد؛ وضعیت=${localRecorder.recordingState}")
                }
                capturing.set(true)
                main.post { events.onAudioStarted() }
                val buffer = ShortArray(bufferBytes / 2)
                var frames = 0L
                // Emit the first successful read immediately so the UI can distinguish a live input from a started recorder.
                var lastReport = 0L
                while (capturing.get()) {
                    val count = localRecorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                    if (count < 0) throw IllegalStateException("خطای خواندن میکروفون: کد $count")
                    if (count == 0) continue
                    var sumSquares = 0.0
                    var peak = 0
                    for (i in 0 until count) {
                        val sample = buffer[i].toInt()
                        val magnitude = kotlin.math.abs(sample)
                        if (magnitude > peak) peak = magnitude
                        sumSquares += sample.toDouble() * sample.toDouble()
                    }
                    frames += count
                    val rms = sqrt(sumSquares / count).toInt()
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 1000) {
                        val reportedFrames = frames
                        main.post { events.onAudioLevel(rms, peak, reportedFrames) }
                        lastReport = now
                    }
                    if (localRecognizer.acceptWaveForm(buffer, count)) {
                        val finalText = parseText(localRecognizer.result)
                        if (finalText.isNotBlank()) main.post { events.onFinal(finalText) }
                    } else {
                        val partial = parsePartial(localRecognizer.partialResult)
                        if (partial.isNotBlank()) main.post { events.onPartial(partial) }
                    }
                }
                val finalText = parseText(localRecognizer.finalResult)
                if (finalText.isNotBlank()) main.post { events.onFinal(finalText) }
            } catch (e: Exception) {
                if (capturing.get()) {
                    main.post { events.onError("خطای ضبط/تشخیص: ${e.localizedMessage ?: e.javaClass.simpleName}") }
                }
            } finally {
                capturing.set(false)
                try { localRecorder?.stop() } catch (_: Exception) {}
                try { localRecorder?.release() } catch (_: Exception) {}
                try { localRecognizer?.close() } catch (_: Exception) {}
                recorder = null
                recognizer = null
            }
        }
    }

    fun stop() {
        capturing.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
    }

    fun close() {
        stop()
        try { model?.close() } catch (_: Exception) {}
        model = null
        prepareExecutor.shutdown()
        audioExecutor.shutdown()
    }

    private fun parseText(json: String?): String = try {
        JSONObject(json ?: "{}").optString("text", "").trim()
    } catch (_: Exception) { "" }

    private fun parsePartial(json: String?): String = try {
        JSONObject(json ?: "{}").optString("partial", "").trim()
    } catch (_: Exception) { "" }

    companion object {
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-fa-0.42.zip"
    }
}
