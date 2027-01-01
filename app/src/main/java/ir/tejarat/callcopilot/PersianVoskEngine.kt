package ir.tejarat.callcopilot

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import java.util.concurrent.Executors

class PersianVoskEngine(private val context: Context) {
    interface Events {
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
    }
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var model: Model? = null
    private var speech: SpeechService? = null

    fun prepare(onProgress: (String) -> Unit, onReady: () -> Unit, onError: (String) -> Unit) {
        if (model != null) { main.post(onReady); return }
        executor.execute {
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
                    ZipInputStream(BufferedInputStream(archive.inputStream())).use { zip ->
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
                model = Model(modelDir.absolutePath)
                main.post(onReady)
            } catch (e: Exception) {
                main.post { onError("آماده‌سازی موتور فارسی ناموفق بود: ${e.localizedMessage ?: "خطای ناشناخته"}") }
            }
        }
    }

    fun start(events: Events) {
        val loaded = model ?: run { events.onError("مدل فارسی هنوز آماده نیست."); return }
        stop()
        try {
            val recognizer = Recognizer(loaded, 16000.0f)
            speech = SpeechService(recognizer, 16000.0f).also { service ->
                service.startListening(object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) {
                        val text = parsePartial(hypothesis)
                        if (text.isNotBlank()) events.onPartial(text)
                    }
                    override fun onResult(hypothesis: String?) {
                        val text = parseText(hypothesis)
                        if (text.isNotBlank()) events.onFinal(text)
                    }
                    override fun onFinalResult(hypothesis: String?) {
                        val text = parseText(hypothesis)
                        if (text.isNotBlank()) events.onFinal(text)
                    }
                    override fun onError(exception: Exception?) {
                        events.onError("خطای دریافت صدا: ${exception?.localizedMessage ?: "نامشخص"}")
                    }
                    override fun onTimeout() { }
                })
            }
        } catch (e: Exception) {
            events.onError("شروع موتور فارسی ممکن نشد: ${e.localizedMessage ?: "خطای ناشناخته"}")
        }
    }

    fun stop() {
        try { speech?.stop() } catch (_: Exception) { }
        try { speech?.shutdown() } catch (_: Exception) { }
        speech = null
    }
    fun close() {
        stop()
        try { model?.close() } catch (_: Exception) { }
        model = null
        executor.shutdown()
    }
    private fun parseText(json: String?): String = try {
        JSONObject(json ?: "{}").optString("text", "").trim()
    } catch (_: Exception) { "" }

    // Vosk partial hypotheses use the JSON key "partial", not "text".
    private fun parsePartial(json: String?): String = try {
        JSONObject(json ?: "{}").optString("partial", "").trim()
    } catch (_: Exception) { "" }

    companion object {
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-fa-0.42.zip"
    }
}
