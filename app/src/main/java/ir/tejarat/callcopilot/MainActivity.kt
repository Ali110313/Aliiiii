package ir.tejarat.callcopilot

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var permissionGranted by mutableStateOf(false)
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionGranted = it
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        setContent {
            MaterialTheme {
                CopilotScreen(permissionGranted, { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) })
            }
        }
    }
}

@Composable
private fun CopilotScreen(permissionGranted: Boolean, requestPermission: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var listening by remember { mutableStateOf(false) }
    var transcript by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("آماده؛ برای آزمایش میکروفون شروع را بزنید.") }
    var suggestion by remember { mutableStateOf("پس از دریافت متن، پاسخ پیشنهادی اینجا نمایش داده می‌شود.") }
    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }
    DisposableEffect(recognizer) { onDispose { recognizer?.destroy() } }

    fun startListening() {
        if (!permissionGranted) { status = "ابتدا مجوز میکروفون را صادر کنید."; return }
        if (recognizer == null) { status = "سرویس تشخیص گفتار روی این گوشی در دسترس نیست."; return }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { status = "میکروفون فعال است؛ صحبت کنید." }
            override fun onBeginningOfSpeech() { listening = true }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false; status = "پایان گفتار؛ برای جمله بعد دوباره شروع کنید." }
            override fun onError(error: Int) {
                listening = false
                status = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "گفتاری تشخیص داده نشد."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "صدایی دریافت نشد یا مکث طولانی بود."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "مجوز میکروفون صادر نشده است."
                    else -> "تشخیص گفتار متوقف شد؛ کد خطا: " + error
                }
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    transcript = (transcript + "\n" + text).trim()
                    suggestion = suggestReply(text)
                }
                listening = false
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    status = "در حال تشخیص: " + text
                    suggestion = suggestReply(text)
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try {
            recognizer.startListening(intent)
            listening = true
            status = "در حال راه‌اندازی تشخیص گفتار…"
        } catch (e: Exception) {
            listening = false
            status = "شروع میکروفون ممکن نشد: " + (e.localizedMessage ?: "خطای نامشخص")
        }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("همراه تماس تجارت", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Right, modifier = Modifier.fillMaxWidth())
            Text("نسخه آزمایشی ۰٫۱ · راهنمای مکالمه بانکی", style = MaterialTheme.typography.bodyMedium)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    "محدودیت مهم: این نسخه فقط میکروفون را برای آزمایش گفتار می‌گیرد. اندروید معمولاً صدای داخلی تماس سیم‌کارت را به برنامه عادی نمی‌دهد و ممکن است هنگام تماس ورودی این برنامه را بی‌صدا کند. از آن برای ضبط یا شنود تماس واقعی استفاده نکنید.",
                    modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium
                )
            }
            Text("وضعیت: " + status, style = MaterialTheme.typography.bodyMedium)
            if (!permissionGranted) {
                Button(onClick = requestPermission, modifier = Modifier.fillMaxWidth()) { Text("اعطای مجوز میکروفون") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { startListening() }, enabled = !listening, modifier = Modifier.weight(1f)) { Text("شروع دریافت گفتار") }
                OutlinedButton(onClick = { recognizer?.stopListening(); listening = false; status = "متوقف شد." }, enabled = listening, modifier = Modifier.weight(1f)) { Text("توقف") }
            }
            Text("متن تشخیص‌داده‌شده", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = transcript, onValueChange = { transcript = it; suggestion = suggestReply(it) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp),
                placeholder = { Text("متن گفتار اینجا نمایش داده می‌شود…") }
            )
            Text("پاسخ پیشنهادی", style = MaterialTheme.typography.titleMedium)
            Card { Text(suggestion, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge) }
            OutlinedButton(onClick = {
                transcript = ""
                suggestion = "پس از دریافت متن، پاسخ پیشنهادی اینجا نمایش داده می‌شود."
                status = "متن پاک شد."
            }, modifier = Modifier.fillMaxWidth()) { Text("پاک‌کردن متن") }
            Text(
                "نسخه بعدی: اتصال امن به موتور هوش مصنوعی، نمایش پاسخ‌های زمینه‌مند و گزارش تماس؛ این امکانات هنوز فعال نیستند.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private fun suggestReply(text: String): String {
    val t = text.lowercase(Locale("fa", "IR"))
    return when {
        listOf("نرخ", "سود", "قسط", "بازپرداخت").any { t.contains(it) } ->
            "برای مقایسه دقیق، فقط نرخ اسمی کافی نیست؛ مبلغ و مدت سپرده‌گذاری، هزینه‌های جانبی، مبلغ تسهیلات، تعداد اقساط و مجموع بازپرداخت را کنار هم بررسی می‌کنیم. رقم نهایی را پس از محاسبه در سامانه رسمی اعلام می‌کنم."
        listOf("مسدود", "برداشت", "سپرده").any { t.contains(it) } ->
            "نگرانی شما درباره دسترسی به وجه مهم است. اجازه بدهید شرایط سپرده، محدودیت برداشت و زمان آزادسازی را از ضوابط جاری بررسی کنیم؛ بدون روشن‌شدن این موارد توصیه‌ای نمی‌کنم."
        listOf("اعتماد", "شکایت", "پیگیری", "مشکل").any { t.contains(it) } ->
            "متوجه نگرانی شما هستم. لطفاً موضوع را دقیق مشخص کنیم تا مسیر پیگیری و زمان پاسخ‌گویی را از واحد مسئول استعلام و نتیجه را به شما اعلام کنم."
        listOf("وقت ندارم", "بعداً", "الان نه").any { t.contains(it) } ->
            "حتماً؛ چه زمان کوتاهی برای تماس مجدد مناسب‌تر است؟ هدفم این است که فقط در صورت مرتبط‌بودن خدمت با نیاز شما توضیح بدهم."
        else ->
            "اجازه بدهید ابتدا نیاز اصلی شما را دقیق متوجه شوم؛ سپس فقط شرایط مرتبط را توضیح می‌دهم و مواردی را که نیاز به استعلام رسمی دارد قطعی اعلام نمی‌کنم."
    }
}
