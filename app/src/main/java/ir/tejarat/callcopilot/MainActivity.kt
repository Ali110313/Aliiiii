package ir.tejarat.callcopilot

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private var micGranted by mutableStateOf(false)
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        setContent {
            MaterialTheme {
                LiveCopilotScreen(
                    micGranted = micGranted,
                    requestMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }
                )
            }
        }
    }
}

@Composable
private fun LiveCopilotScreen(micGranted: Boolean, requestMic: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var customerText by remember { mutableStateOf("") }
    var partialText by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("برای شروع، گوشی مکالمه را روی بلندگو بگذارید و این گوشی را نزدیک آن قرار دهید.") }
    var status by remember { mutableStateOf("آماده · تشخیص گفتار فقط روی همین گوشی، در صورت پشتیبانی") }
    var category by remember { mutableStateOf("عمومی") }
    var confidence by remember { mutableStateOf("—") }
    var nextQuestions by remember { mutableStateOf(listOf<String>()) }
    var listening by remember { mutableStateOf(false) }
    var consentConfirmed by remember { mutableStateOf(false) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val recognizer = remember {
        if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else null
    }
    DisposableEffect(recognizer) {
        onDispose {
            handler.removeCallbacksAndMessages(null)
            recognizer?.destroy()
        }
    }

    fun analyze(text: String) {
        if (text.isBlank()) return
        val result = ImprovedOfflineBankAssistant.respond(text)
        answer = result.reply
        category = result.category
        confidence = result.confidence
        nextQuestions = result.questions
        status = result.status
    }

    fun stopLive() {
        listening = false
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.stopListening() } catch (_: Exception) {}
        status = "شنود محیط متوقف شد؛ هیچ فایل صوتی ذخیره نشده است."
    }

    fun startLive() {
        if (!micGranted) { status = "درخواست دسترسی میکروفون نمایش داده می‌شود؛ اجازه را انتخاب کنید و دوباره شروع شنیدن را بزنید."; requestMic(); return }
        if (!consentConfirmed) { status = "ابتدا تأیید کنید که مجوز سازمانی و اطلاع‌رسانی/رضایت لازم برای استفاده از مکالمه را دارید."; return }
        if (recognizer == null) {
            status = "مجوز میکروفون موجود است، اما سرویس تشخیص گفتار آفلاین روی این گوشی در دسترس نیست. برای حفظ محرمانگی به سرویس ابری وصل نمی‌شویم؛ باید موتور فارسی سازگار نصب شود."
            return
        }
        listening = true
        status = "گوش‌دادن زنده فعال است · پردازش روی دستگاه"
        fun beginSegment() {
            if (!listening) return
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status = "در حال شنیدن مکالمه از بلندگو…" }
                override fun onBeginningOfSpeech() { listening = true }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { status = "در حال تکمیل تشخیص گفتار…" }
                override fun onError(error: Int) {
                    if (!listening) return
                    status = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "خطای ورودی صدا؛ میکروفون را بررسی کنید."
                        SpeechRecognizer.ERROR_CLIENT -> "سرویس تشخیص گفتار درخواست را رد کرد؛ سرویس گفتار گوشی را بررسی کنید."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "مجوز میکروفون صادر نشده است."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "سرویس تشخیص گفتار پاسخ نداد؛ وضعیت بسته آفلاین فارسی را بررسی کنید."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "گفتاری تشخیص داده نشد؛ دوباره تلاش می‌کنم."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "سرویس تشخیص گفتار مشغول است؛ کمی صبر می‌کنم."
                        else -> "خطای تشخیص گفتار با کد $error"
                    }
                    handler.postDelayed({ beginSegment() }, 1500)
                }
                override fun onResults(results: Bundle?) {
                    if (!listening) return
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    if (spoken.isNotBlank()) {
                        customerText = (customerText + " " + spoken).trim()
                        partialText = ""
                        analyze(customerText)
                        status = "گفتار دریافت و تحلیل شد · همچنان گوش می‌دهم"
                    }
                    handler.postDelayed({ beginSegment() }, 250)
                }
                override fun onPartialResults(results: Bundle?) {
                    if (!listening) return
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    if (spoken.isNotBlank()) {
                        partialText = spoken
                        analyze((customerText + " " + spoken).trim())
                        status = "در حال تشخیص زنده گفتار…"
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            try { recognizer.startListening(intent) }
            catch (_: Exception) {
                status = "شروع شنیدن ممکن نشد؛ دوباره تلاش می‌کنم."
                handler.postDelayed({ beginSegment() }, 800)
            }
        }
        beginSegment()
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("همراه تماس تجارت", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Right)
            Text("دستیار مکالمه زنده با گوشی دوم · نسخه آزمایشی", style = MaterialTheme.typography.bodyMedium)
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("روش استفاده", fontWeight = FontWeight.Bold)
                    Text("گوشی اول: تماس با مشتری روی بلندگو. گوشی دوم: این برنامه را باز و نزدیک بلندگوی گوشی اول قرار دهید. صفحه باید روشن و برنامه در پیش‌زمینه باشد.")
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("محرمانگی و مجوز استفاده", fontWeight = FontWeight.Bold)
                    Text("فقط با مجوز بانک و رعایت اطلاع‌رسانی/رضایت لازم از مکالمه واقعی استفاده کنید. اطلاعات هویتی، شماره کارت/حساب، رمز، رمز پویا یا اطلاعات محرمانه را وارد یا تکرار نکنید. برنامه عمداً از تشخیص گفتار روی‌دستگاه استفاده می‌کند و به سرویس ابری جایگزین متصل نمی‌شود.")
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = consentConfirmed, onCheckedChange = { consentConfirmed = it }, enabled = !listening)
                        Text("مجوز سازمانی و رضایت/اطلاع‌رسانی لازم را دارم.")
                    }
                }
            }
            Text("وضعیت: $status", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { startLive() }, enabled = !listening, modifier = Modifier.weight(1f)) { Text("شروع شنیدن زنده") }
                OutlinedButton(onClick = { stopLive() }, enabled = listening, modifier = Modifier.weight(1f)) { Text("توقف") }
            }
            if (!micGranted) TextButton(onClick = requestMic) { Text("صدور مجوز میکروفون") }
            if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                Text("هشدار سازگاری: سرویس تشخیص گفتار آفلاین روی این دستگاه در دسترس تشخیص داده نشد. برنامه برای حفظ محرمانگی، صدا را به اینترنت ارسال نمی‌کند.", color = MaterialTheme.colorScheme.error)
            }
            Divider()
            Text("متن مکالمه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = customerText, onValueChange = { customerText = it; analyze(it) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 125.dp),
                placeholder = { Text("متن تشخیص‌داده‌شده یا خلاصه مکالمه…") }
            )
            if (partialText.isNotBlank()) Text("در حال شنیدن: $partialText", color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { analyze(customerText) }, enabled = customerText.isNotBlank(), modifier = Modifier.weight(1f)) { Text("تحلیل مجدد") }
                OutlinedButton(onClick = { customerText = ""; partialText = ""; answer = "در انتظار مکالمه بعدی…"; category = "عمومی"; confidence = "—"; nextQuestions = emptyList(); status = "متن مکالمه پاک شد." }, modifier = Modifier.weight(1f)) { Text("پاک‌کردن متن") }
            }
            Divider()
            Text("پاسخ پیشنهادی برای گفتن به مشتری", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = {}, label = { Text("موضوع: $category") })
                AssistChip(onClick = {}, label = { Text("اطمینان: $confidence") })
            }
            Card {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(answer, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (nextQuestions.isNotEmpty()) {
                Text("سؤال تکمیلی پیشنهادی", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                nextQuestions.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
            OutlinedButton(onClick = {
                val clip = android.content.ClipData.newPlainText("پاسخ پیشنهادی", answer)
                (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
                status = "پاسخ کپی شد."
            }, modifier = Modifier.fillMaxWidth()) { Text("کپی پاسخ") }
            Text("این نسخه نمونه اولیه شنیدن زنده است. کیفیت تشخیص فارسی به سرویس آفلاین نصب‌شده روی گوشی وابسته است؛ در مکالمه شلوغ، فاصله زیاد یا هم‌زمانی صحبت‌ها ممکن است متن ناقص باشد. پاسخ بانکی را پیش از اعلام، با سامانه و بخشنامه جاری تطبیق دهید.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
