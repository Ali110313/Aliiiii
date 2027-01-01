package ir.tejarat.callcopilot

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var customerText by remember { mutableStateOf("") }
    var partialText by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("برای شروع، گوشی مکالمه را روی بلندگو بگذارید و این گوشی را نزدیک آن قرار دهید.") }
    var status by remember { mutableStateOf("آماده · تشخیص گفتار فقط روی همین گوشی، در صورت پشتیبانی") }
    var lastEngineStage by remember { mutableStateOf("هنوز آماده‌سازی شروع نشده است.") }
    var category by remember { mutableStateOf("عمومی") }
    var confidence by remember { mutableStateOf("—") }
    var nextQuestions by remember { mutableStateOf(listOf<String>()) }
    var listening by remember { mutableStateOf(false) }
    var acceptFinalAfterStop by remember { mutableStateOf(false) }
    var audioStarted by remember { mutableStateOf(false) }
    var audioRms by remember { mutableStateOf(0) }
    var audioPeak by remember { mutableStateOf(0) }
    var audioFrames by remember { mutableStateOf(0L) }
    var micTestResult by remember { mutableStateOf("آزمایش مستقل میکروفون هنوز انجام نشده است.") }
    var consentConfirmed by remember { mutableStateOf(false) }
    val engine = remember { PersianVoskEngine(context.applicationContext) }
    DisposableEffect(engine) {
        onDispose { engine.close() }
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
        // Keep the last partial transcript visible while Vosk flushes its final result.
        listening = false
        acceptFinalAfterStop = true
        engine.stop()
        val stageAtStop = status
        status = "شنیدن متوقف شد؛ مرحلهٔ آخر موتور: $lastEngineStage. وضعیت هنگام توقف: $stageAtStop. در حال نهایی‌سازی متن؛ فایل صوتی ذخیره نمی‌شود."
        mainHandler.postDelayed({
            if (acceptFinalAfterStop) {
                status = when {
                    customerText.isNotBlank() -> "متن تشخیص‌داده‌شده نگه داشته شد؛ فایل صوتی ذخیره نمی‌شود."
                    partialText.isNotBlank() -> "متن بالا پیش‌نویس تشخیص گفتار است؛ نتیجه نهایی دریافت نشد. فایل صوتی ذخیره نمی‌شود."
                    lastEngineStage.contains("دریافت مدل فارسی") || stageAtStop.contains("دریافت مدل فارسی") ->
                        "مدل فارسی هنوز در حال دانلود است و آماده نشده؛ به همین دلیل هنوز متنی قابل تشخیص نیست. دانلود در پس‌زمینه ادامه دارد؛ برنامه را باز نگه دارید و تا نمایش «میکروفون واقعاً فعال شد» دوباره توقف نزنید. آخرین پیشرفت: $lastEngineStage"
                    else -> "متنی دریافت نشد. مرحلهٔ آخر موتور: $lastEngineStage. وضعیت پیش از توقف: $stageAtStop."
                }
            }
        }, 2500L)
    }

    fun beginVoskListening() {
        if (!listening) return
        mainHandler.postDelayed({
            if (listening && partialText.isBlank() && customerText.isBlank()) {
                status = "میکروفون در حالت شنیدن است، اما هنوز هیچ متن فارسی دریافت نشده؛ گوشی دوم را نزدیک بلندگوی گوشی اول بگذارید و واضح صحبت کنید. اگر ادامه داشت، مجوز/میکروفون را بررسی می‌کنیم."
            }
        }, 8000)
        engine.start(object : PersianVoskEngine.Events {
            override fun onAudioStarted() {
                mainHandler.post { audioStarted = true; lastEngineStage = "میکروفون شروع به ضبط کرد."; status = "میکروفون واقعاً فعال شد؛ در حال دریافت نمونه صوتی…" }
            }
            override fun onAudioLevel(rms: Int, peak: Int, totalFrames: Long) {
                mainHandler.post {
                    audioRms = rms
                    audioPeak = peak
                    audioFrames = totalFrames
                    if (listening && totalFrames > 0 && partialText.isBlank()) {
                        status = if (rms > 0) "صدا از میکروفون دریافت می‌شود؛ موتور فارسی در حال تشخیص گفتار است…" else "میکروفون فعال است، اما شدت صدای دریافتی صفر است."
                    }
                }
            }
            override fun onPartial(text: String) {
                mainHandler.post {
                    if (listening) {
                        partialText = text
                        analyze((customerText + " " + text).trim())
                        status = "در حال تشخیص زنده فارسی · پردازش روی گوشی"
                    }
                }
            }
            override fun onFinal(text: String) {
                mainHandler.post {
                    // AudioRecord is stopped asynchronously; accept the final Vosk result even
                    // after the user pressed Stop. Otherwise the last sentence was silently dropped.
                    if ((listening || acceptFinalAfterStop) && text.isNotBlank()) {
                        customerText = (customerText + " " + text).trim()
                        partialText = ""
                        analyze(customerText)
                        if (listening) {
                            status = "گفتار فارسی دریافت شد · همچنان گوش می‌دهم"
                        } else {
                            acceptFinalAfterStop = false
                            status = "متن نهایی مکالمه ثبت شد؛ فایل صوتی ذخیره نشده است."
                        }
                    }
                }
            }
            override fun onError(message: String) {
                mainHandler.post {
                    if (listening) {
                        audioStarted = false
                        listening = false
                        partialText = ""
                        lastEngineStage = message
                        status = message
                        engine.stop()
                    }
                }
            }
        })
    }

    fun startLive() {
        if (!micGranted) {
            status = "ابتدا مجوز میکروفون را صادر کنید."
            requestMic()
            return
        }
        if (!consentConfirmed) {
            status = "ابتدا تأیید کنید که مجوز سازمانی و اطلاع‌رسانی/رضایت لازم را دارید."
            return
        }
        if (listening) return
        acceptFinalAfterStop = false
        listening = true
        audioStarted = false
        audioRms = 0
        audioPeak = 0
        audioFrames = 0L
        lastEngineStage = "شروع درخواست آماده‌سازی مدل فارسی."
        status = "در حال آماده‌سازی موتور فارسی آفلاین…"
        // One watchdog checks the entire startup path; it does not depend on a particular status string.
        mainHandler.postDelayed({
            if (listening && !audioStarted) {
                status = "مهلت راه‌اندازی به پایان رسید؛ میکروفون هنوز شروع نشده است. آخرین مرحلهٔ ثبت‌شده: $lastEngineStage. اگر دانلود مدل تمام شده، احتمالاً بارگذاری موتور یا شروع AudioRecord متوقف شده است."
            }
        }, 90_000L)
        engine.prepare(
            onProgress = { message ->
                lastEngineStage = message
                // Keep download progress visible even if the user pressed Stop during first-time setup.
                status = message
            },
            onReady = {
                lastEngineStage = "مدل فارسی با موفقیت بارگذاری شد."
                if (listening) {
                    status = "مدل فارسی آماده است؛ میکروفون فعال می‌شود…"
                    beginVoskListening()
                } else {
                    status = "مدل فارسی آماده شد. برای شروع تشخیص گفتار، دکمهٔ شروع شنیدن زنده را بزنید."
                }
            },
            onError = { message ->
                listening = false
                lastEngineStage = message
                status = message + " برای دریافت اولیه مدل، اینترنت و فضای خالی کافی لازم است."
            }
        )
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
            Text("عیب‌یابی میکروفون: ${if (audioStarted) "فعال" else "هنوز فعال نشده"} · شدت صدا RMS: $audioRms · قله صدا: $audioPeak · نمونه‌های دریافت‌شده: $audioFrames", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { startLive() }, enabled = !listening, modifier = Modifier.weight(1f)) { Text("شروع شنیدن زنده") }
                OutlinedButton(onClick = { stopLive() }, enabled = listening, modifier = Modifier.weight(1f)) { Text("توقف") }
            }
            OutlinedButton(
                onClick = {
                    status = "در حال آزمایش مستقل سخت‌افزار میکروفون…"
                    engine.testMicrophone { result -> micTestResult = result; status = result }
                },
                enabled = !listening,
                modifier = Modifier.fillMaxWidth()
            ) { Text("آزمایش مستقل میکروفون (بدون موتور فارسی)") }
            Text(micTestResult, style = MaterialTheme.typography.bodySmall)
            if (!micGranted) TextButton(onClick = requestMic) { Text("صدور مجوز میکروفون") }
            Text("موتور تشخیص فارسی Vosk روی خود گوشی اجرا می‌شود. فقط برای دریافت اولیه مدل به اینترنت نیاز است؛ پس از نصب مدل، تشخیص گفتار آفلاین است.", style = MaterialTheme.typography.bodySmall)
            Divider()
            Text("متن مکالمه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = if (partialText.isNotBlank()) (customerText + " " + partialText).trim() else customerText,
                onValueChange = { customerText = it; partialText = ""; analyze(it) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 125.dp),
                placeholder = { Text("متن تشخیص‌داده‌شده یا خلاصه مکالمه…") }
            )
            if (partialText.isNotBlank()) Text("پیش‌نمایش زنده گفتار (هنوز نهایی نشده): $partialText", color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { analyze(customerText) }, enabled = customerText.isNotBlank(), modifier = Modifier.weight(1f)) { Text("تحلیل مجدد") }
                OutlinedButton(onClick = { acceptFinalAfterStop = false; customerText = ""; partialText = ""; answer = "در انتظار مکالمه بعدی…"; category = "عمومی"; confidence = "—"; nextQuestions = emptyList(); status = "متن مکالمه پاک شد." }, modifier = Modifier.weight(1f)) { Text("پاک‌کردن متن") }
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
            Text("این نسخه از مدل فارسی آفلاین استفاده می‌کند. دقت مدل در مکالمه شلوغ، فاصله زیاد یا هم‌زمانی صحبت‌ها ممکن است کاهش یابد. پاسخ بانکی را پیش از اعلام، با سامانه و بخشنامه جاری تطبیق دهید.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
