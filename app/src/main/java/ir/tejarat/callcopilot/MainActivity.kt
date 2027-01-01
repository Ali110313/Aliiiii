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
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import androidx.compose.ui.text.input.PasswordVisualTransformation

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
    var apiKey by remember { mutableStateOf("") }
    var apiBase by remember { mutableStateOf("https://api.openai.com/v1/chat/completions") }
    var model by remember { mutableStateOf("gpt-4o-mini") }
    var aiBusy by remember { mutableStateOf(false) }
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
            Text("راهنمای سریع هنگام تماس", style = MaterialTheme.typography.titleMedium)
            Text("چون این گوشی نمی‌تواند صدای تماس را به اپ بدهد، موضوع یا اعتراض مشتری را انتخاب کن تا متن پیشنهادی فوراً نمایش داده شود.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { suggestion = quickReply("مشتری درباره طرح ممتاز و شرایط تسهیلات سؤال دارد.") }, modifier = Modifier.weight(1f)) { Text("طرح ممتاز") }
                OutlinedButton(onClick = { suggestion = quickReply("مشتری درباره باجت و شرایط خرید اقساطی سؤال دارد.") }, modifier = Modifier.weight(1f)) { Text("باجت") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { suggestion = quickReply("مشتری درباره همراه بانک و فعال‌سازی آن سؤال دارد.") }, modifier = Modifier.weight(1f)) { Text("همراه‌بانک") }
                OutlinedButton(onClick = { suggestion = quickReply("مشتری درباره دستگاه کارتخوان و درگاه پرداخت سؤال دارد.") }, modifier = Modifier.weight(1f)) { Text("کارتخوان/درگاه") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { suggestion = quickReply("مشتری به هزینه‌ها و کارمزد اعتراض دارد.") }, modifier = Modifier.weight(1f)) { Text("هزینه و کارمزد") }
                OutlinedButton(onClick = { suggestion = quickReply("مشتری اعتماد ندارد و درباره امنیت اطلاعات نگران است.") }, modifier = Modifier.weight(1f)) { Text("اعتماد/امنیت") }
            }
            if (!permissionGranted) {
                Button(onClick = requestPermission, modifier = Modifier.fillMaxWidth()) { Text("اعطای مجوز میکروفون") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { startListening() }, enabled = !listening, modifier = Modifier.weight(1f)) { Text("شروع دریافت گفتار") }
                OutlinedButton(onClick = { recognizer?.stopListening(); listening = false; status = "متوقف شد." }, enabled = listening, modifier = Modifier.weight(1f)) { Text("توقف") }
            }
            Text("یادداشت یا متن مشتری", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = transcript, onValueChange = { transcript = it; suggestion = suggestReply(it) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp),
                placeholder = { Text("در تماس، خلاصه حرف مشتری را اینجا تایپ یا دیکته کن…") }
            )
            Text("دستیار هوش مصنوعی آنلاین", style = MaterialTheme.typography.titleLarge)
            Text("برای استفاده، کلید API ارائه‌دهنده را وارد کن. کلید فقط تا بسته‌شدن برنامه در حافظه می‌ماند و در فایل APK قرار داده نشده است.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, modifier = Modifier.fillMaxWidth(), label = { Text("کلید API") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            OutlinedTextField(value = model, onValueChange = { model = it }, modifier = Modifier.fillMaxWidth(), label = { Text("نام مدل") }, singleLine = true)
            OutlinedTextField(value = apiBase, onValueChange = { apiBase = it }, modifier = Modifier.fillMaxWidth(), label = { Text("نشانی API سازگار با OpenAI") }, singleLine = true)
            Button(onClick = {
                val question = transcript.trim()
                if (apiKey.isBlank()) { status = "ابتدا کلید API را وارد کنید." }
                else if (question.isBlank()) { status = "ابتدا متن یا خلاصه صحبت مشتری را وارد کنید." }
                else {
                    aiBusy = true
                    status = "در حال دریافت پاسخ از هوش مصنوعی آنلاین…"
                    Thread {
                        try {
                            val conn = (URL(apiBase.trim()).openConnection() as HttpURLConnection)
                            conn.requestMethod = "POST"
                            conn.connectTimeout = 20000
                            conn.readTimeout = 45000
                            conn.doOutput = true
                            conn.setRequestProperty("Content-Type", "application/json")
                            conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim())
                            val body = JSONObject().apply {
                                put("model", model.trim())
                                put("temperature", 0.3)
                                put("messages", org.json.JSONArray().apply {
                                    put(JSONObject().put("role", "system").put("content", "تو دستیار حرفه‌ای مکالمات بانک تجارت هستی. فقط به فارسی پاسخ بده. پاسخ پیشنهادی کوتاه، مؤدبانه، دقیق و قابل گفتن در تماس باشد. درباره نرخ، سقف، کارمزد، شرایط طرح‌ها، مدارک و زمان‌بندی هیچ عدد یا قاعده‌ای را حدس نزن؛ اگر داده رسمی در متن نیست بگو باید از سامانه یا بخشنامه جاری استعلام شود. هرگز رمز، رمز پویا، CVV2 یا اطلاعات محرمانه مشتری را درخواست نکن. اطلاعات مشتری را تکرار یا افشا نکن. اگر موضوع شکایت است، همدلی کن و مسیر پیگیری رسمی را پیشنهاد بده. خروجی را در قالب یک پاسخ آماده برای کارمند بانک بنویس."))
                                    put(JSONObject().put("role", "user").put("content", question))
                                })
                            }
                            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                            val code = conn.responseCode
                            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                            val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            conn.disconnect()
                            if (code !in 200..299) throw Exception("خطای سرویس ($code): " + raw.take(500))
                            val answer = JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                            android.os.Handler(context.mainLooper).post { suggestion = answer; status = "پاسخ هوش مصنوعی دریافت شد."; aiBusy = false }
                        } catch (e: Exception) {
                            android.os.Handler(mainLooper).post { status = "ارتباط با هوش مصنوعی ناموفق بود: " + (e.localizedMessage ?: "خطای شبکه"); aiBusy = false }
                        }
                    }.start()
                }
            }, enabled = !aiBusy, modifier = Modifier.fillMaxWidth()) { Text(if (aiBusy) "در حال پردازش…" else "دریافت پاسخ هوش مصنوعی") }
\n            Text("پاسخ پیشنهادی", style = MaterialTheme.typography.titleMedium)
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

private fun quickReply(text: String): String = when {
    text.contains("طرح ممتاز") -> "برای اینکه شرایط را دقیق و منصفانه بررسی کنیم، ابتدا مبلغ موردنیاز و زمان مدنظر شما را مشخص می‌کنیم. سپس مدت سپرده‌گذاری، محدودیت برداشت، وثایق، هزینه‌ها و مجموع بازپرداخت را طبق ضوابط روز بانک بررسی می‌کنم. تا پیش از استعلام سامانه، سقف یا نرخ قطعی اعلام نمی‌کنم."
    text.contains("باجت") -> "باجت را بر اساس نیاز خرید و شرایط فعلی شما توضیح می‌دهم. لطفاً ابتدا بفرمایید چه نوع خریدی مدنظر دارید؛ سپس فروشگاه‌های طرف قرارداد، اعتبار قابل استفاده، اقساط، کارمزد و شرایط بازپرداخت را از اطلاعات به‌روز بررسی می‌کنیم."
    text.contains("همراه بانک") -> "برای راه‌اندازی همراه‌بانک، مرحله‌به‌مرحله از مسیر رسمی بانک راهنمایی‌تان می‌کنم. لطفاً رمز، رمز پویا، CVV2 یا اطلاعات محرمانه را برای هیچ‌کس ارسال نکنید؛ اگر خطا دارید، متن خطا را بفرمایید تا مسیر درست را مشخص کنیم."
    text.contains("کارتخوان") -> "برای انتخاب کارتخوان یا درگاه، نوع فعالیت، تعداد تراکنش و نیاز تسویه شما مهم است. شرایط پذیرندگی، مدارک، زمان تسویه، هزینه‌ها و پشتیبانی را طبق ضوابط جاری بررسی می‌کنم و قبل از آن وعده زمان یا هزینه قطعی نمی‌دهم."
    text.contains("هزینه") -> "حق دارید هزینه نهایی را قبل از تصمیم بدانید. اجازه بدهید همه هزینه‌های مستقیم و جانبی را جداگانه بررسی کنیم و مبلغ نهایی را از تعرفه و سامانه رسمی اعلام کنم؛ صرفاً به یک عنوان یا نرخ اسمی اکتفا نمی‌کنیم."
    text.contains("امنیت") -> "نگرانی شما درباره امنیت کاملاً قابل‌درک است. اطلاعات محرمانه‌ای مثل رمز، رمز پویا و CVV2 را از شما نمی‌خواهم. هر اقدام را فقط از مسیر رسمی بانک و با توضیح روشن درباره مجوزها و نحوه استفاده انجام می‌دهیم."
    else -> suggestReply(text)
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
