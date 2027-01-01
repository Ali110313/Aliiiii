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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var micGranted by mutableStateOf(false)
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        setContent {
            MaterialTheme {
                OfflineCopilotScreen(
                    micGranted = micGranted,
                    requestMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }
                )
            }
        }
    }
}

@Composable
private fun OfflineCopilotScreen(micGranted: Boolean, requestMic: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var customerText by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("موضوع مشتری را بنویسید یا با میکروفون دیکته کنید؛ پاسخ پیشنهادی کاملاً روی گوشی تولید می‌شود.") }
    var status by remember { mutableStateOf("آماده · موتور آفلاین فعال است") }
    var category by remember { mutableStateOf("عمومی") }
    var confidence by remember { mutableStateOf("—") }
    var nextQuestions by remember { mutableStateOf(listOf<String>()) }
    var listening by remember { mutableStateOf(false) }
    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }
    DisposableEffect(recognizer) { onDispose { recognizer?.destroy() } }

    fun analyze(text: String) {
        val result = OfflineBankAssistant.respond(text)
        answer = result.reply
        category = result.category
        confidence = result.confidence
        nextQuestions = result.questions
        status = result.status
    }

    fun beginDictation() {
        if (!micGranted) { status = "برای دیکته، مجوز میکروفون را صادر کنید."; return }
        if (recognizer == null) { status = "سرویس تشخیص گفتار فارسی روی گوشی در دسترس نیست؛ متن را تایپ کنید."; return }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { status = "میکروفون آماده است؛ صحبت کنید." }
            override fun onBeginningOfSpeech() { listening = true }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false; status = "دیکته پایان یافت؛ دکمه تحلیل را بزنید." }
            override fun onError(error: Int) { listening = false; status = "دیکته انجام نشد (کد $error). متن را تایپ کنید یا دوباره تلاش کنید." }
            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) customerText = (customerText + " " + spoken).trim()
                listening = false
                status = "متن دریافت شد؛ برای ساخت پاسخ تحلیل را بزنید."
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val spoken = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) status = "در حال تشخیص: $spoken"
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try { recognizer.startListening(intent); listening = true; status = "در حال فعال‌سازی میکروفون…" }
        catch (e: Exception) { listening = false; status = "شروع دیکته ممکن نشد؛ متن را تایپ کنید." }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Text("همراه تماس تجارت", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Right)
            Text("دستیار آفلاین مکالمات بانکی · نسخه ارتقایافته", style = MaterialTheme.typography.bodyMedium)
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("بدون کلید API · بدون اینترنت · بدون ارسال متن مشتری", fontWeight = FontWeight.Bold)
                    Text("پاسخ‌ها با موتور قواعد و بانک سناریوهای داخلی تولید می‌شوند؛ این نسخه مدل زبانی ابری نیست و مقررات متغیر را از سامانه بانک دریافت نمی‌کند.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text("محدودیت تماس: اندروید معمولاً صدای داخلی تماس سیم‌کارت را به اپ عادی نمی‌دهد. میکروفون فقط برای دیکته جداگانه است و این برنامه تماس را ضبط یا شنود نمی‌کند. اطلاعات شناسایی و محرمانه مشتری را وارد نکنید.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
            Text("وضعیت: $status", style = MaterialTheme.typography.bodySmall)
            Text("موضوع سریع", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val quickTopics = listOf("تسهیلات و وام", "طرح ممتاز", "باجت و خرید اقساطی", "سپرده و مسدودی", "کارت و رمز", "همراه‌بانک", "کارتخوان و درگاه", "کارمزد و هزینه", "شکایت و تأخیر", "امنیت و کلاهبرداری", "افتتاح حساب", "انتقال وجه")
            quickTopics.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { topic ->
                        OutlinedButton(
                            onClick = { customerText = topic; analyze(topic) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 8.dp)
                        ) { Text(topic, textAlign = TextAlign.Center) }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text("حرف مشتری / خلاصه مکالمه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = customerText, onValueChange = { customerText = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 125.dp),
                placeholder = { Text("مثلاً: مشتری می‌گوید مبلغ قسط با چیزی که اعلام شده فرق دارد…") }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { analyze(customerText) }, enabled = customerText.isNotBlank(), modifier = Modifier.weight(1f)) { Text("تحلیل و ساخت پاسخ") }
                OutlinedButton(onClick = { beginDictation() }, enabled = !listening, modifier = Modifier.weight(1f)) { Text("دیکته فارسی") }
            }
            if (listening) OutlinedButton(onClick = { recognizer?.stopListening(); listening = false; status = "دیکته متوقف شد." }, modifier = Modifier.fillMaxWidth()) { Text("توقف دیکته") }
            if (!micGranted) TextButton(onClick = requestMic) { Text("صدور مجوز میکروفون برای دیکته") }
            Divider()
            Text("تحلیل موتور آفلاین", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = {}, label = { Text("موضوع: $category") })
                AssistChip(onClick = {}, label = { Text("اطمینان: $confidence") })
            }
            Card {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("پاسخ پیشنهادی برای گفتن به مشتری", fontWeight = FontWeight.Bold)
                    Text(answer, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (nextQuestions.isNotEmpty()) {
                Text("سؤال‌های تکمیلی برای روشن‌شدن موضوع", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                nextQuestions.forEach { q -> Text("• $q", style = MaterialTheme.typography.bodyMedium) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = {
                    val clip = android.content.ClipData.newPlainText("پاسخ پیشنهادی", answer)
                    (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
                    status = "پاسخ در حافظه موقت گوشی کپی شد."
                }, modifier = Modifier.weight(1f)) { Text("کپی پاسخ") }
                OutlinedButton(onClick = {
                    customerText = ""
                    answer = "موضوع مشتری را بنویسید یا با میکروفون دیکته کنید."
                    category = "عمومی"; confidence = "—"; nextQuestions = emptyList()
                    status = "آماده · متن قبلی پاک شد"
                }, modifier = Modifier.weight(1f)) { Text("مکالمه جدید") }
            }
            Text("یادآوری حرفه‌ای: اعداد، نرخ‌ها، سقف‌ها، مدارک، کارمزد و زمان‌بندی فقط پس از استعلام از سامانه یا بخشنامه معتبر اعلام شوند. در صورت ابهام، پاسخ قطعی ندهید.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private data class OfflineReply(
    val category: String,
    val confidence: String,
    val reply: String,
    val questions: List<String>,
    val status: String
)

private object OfflineBankAssistant {
    private data class Rule(
        val category: String,
        val keywords: List<String>,
        val reply: String,
        val questions: List<String>
    )

    private val rules = listOf(
        Rule("اعتراض به قسط یا بدهی", listOf("قسط", "اقساط", "بدهی", "مبلغ برداشت", "برداشت شده", "سررسید"),
            "متوجه‌ام که اختلاف مبلغ قسط یا برداشت برای شما نگران‌کننده است. برای اینکه پاسخ دقیق بدهم، ابتدا قرارداد و گردش مربوط به همان سررسید را از مسیر مجاز بررسی می‌کنیم. تا پیش از تطبیق اطلاعات، علت یا مبلغ قطعی اعلام نمی‌کنم. اگر مغایرت تأیید شود، درخواست بررسی و پیگیری ثبت می‌شود.",
            listOf("مغایرت مربوط به کدام تاریخ یا سررسید است؟", "مبلغ مورد انتظار و مبلغ مشاهده‌شده چقدر است؟", "آیا پرداخت از حساب انجام شده یا هنوز بدهی نمایش داده می‌شود؟")),
        Rule("تسهیلات و وام", listOf("وام", "تسهیلات", "وام فوری", "وام ازدواج", "وام فرزند", "ضامن", "وثیقه", "اعتبارسنجی"),
            "شرایط تسهیلات به نوع طرح، امتیاز یا میانگین حساب، اعتبارسنجی، وثایق و ضوابط جاری بستگی دارد. برای اعلام پاسخ قابل اتکا، نوع تسهیلات و وضعیت درخواست را در سامانه مربوط بررسی می‌کنم؛ بدون استعلام، مبلغ، نرخ یا زمان پرداخت را قطعی اعلام نمی‌کنم.",
            listOf("کدام نوع تسهیلات مدنظر شماست؟", "درخواست ثبت شده یا در مرحله بررسی شرایط هستید؟", "اولویت شما مبلغ، مدت بازپرداخت یا نوع ضمانت است؟")),
        Rule("طرح ممتاز", listOf("ممتاز", "طرح امتیازی", "میانگین حساب", "معدل حساب"),
            "برای بررسی طرح ممتاز باید ضوابط جاری، نحوه محاسبه امتیاز، مدت و مبلغ سپرده، امکان برداشت، نرخ و هزینه‌های جانبی و شرایط ضمانت را کنار هم دید. اجازه بدهید شرایط قابل اعمال بر حساب شما را از سامانه رسمی بررسی کنم؛ صرفاً بر اساس توضیحات شفاهی عدد قطعی نمی‌دهم.",
            listOf("هدف شما دریافت تسهیلات است یا مقایسه بازده سپرده؟", "چه مدت می‌توانید وجه را نگهداری کنید؟", "آیا دسترسی به اصل وجه در طول دوره برایتان ضروری است؟")),
        Rule("باجت و خرید اقساطی", listOf("باجت", "خرید اقساطی", "اقساطی", "اعتبار خرید", "اعتبار خرید کالا"),
            "برای راهنمایی درست درباره باجت باید امکان استفاده برای نوع خرید، فروشگاه یا پذیرنده طرف قرارداد، اعتبار تخصیص‌یافته، هزینه نهایی و برنامه بازپرداخت بررسی شود. شرایط نمایش‌داده‌شده در اپ یا سامانه را مبنا قرار می‌دهیم و پیش از آن وعده اعتبار یا پذیرنده قطعی نمی‌دهم.",
            listOf("چه کالایی یا خدمتی می‌خواهید بخرید؟", "از کدام فروشگاه یا پذیرنده قصد خرید دارید؟", "در اپ، اعتبار یا خطای مشخصی نمایش داده می‌شود؟")),
        Rule("سپرده و مسدودی", listOf("سپرده", "مسدود", "مسدودی", "بلوکه", "آزادسازی", "برداشت وجه", "شکستن سپرده"),
            "نگرانی درباره دسترسی به وجه کاملاً مهم است. باید نوع سپرده، علت و مستند مسدودی، تاریخ سررسید و شرایط برداشت یا آزادسازی بررسی شود. تا زمانی که وضعیت حساب و ضابطه مربوط تأیید نشده، زمان آزادسازی یا امکان برداشت را قطعی اعلام نمی‌کنم.",
            listOf("مسدودی مربوط به سپرده است یا موجودی حساب؟", "تاریخ سررسید یا تاریخ ایجاد مسدودی چه زمانی است؟", "در پیام یا رسید بانکی چه علت یا شناسه‌ای درج شده است؟")),
        Rule("کارت و رمز", listOf("کارت", "رمز اول", "رمز دوم", "رمز پویا", "cvv", "تاریخ انقضا", "کارت منقضی"),
            "برای حفظ امنیت، هیچ‌وقت رمز اول، رمز پویا، CVV2 یا اطلاعات کامل کارت را برای من یا هیچ فرد دیگری بیان نکنید. فقط نوع خطا و مرحله‌ای را که با مشکل مواجه شده‌اید بفرمایید تا مسیر رسمی رفع مشکل را توضیح بدهم.",
            listOf("مشکل هنگام خرید، دریافت رمز پویا یا استفاده از خودپرداز رخ می‌دهد؟", "پیام خطا دقیقاً چه مفهومی دارد؟ لطفاً اطلاعات کارت را ننویسید.")),
        Rule("همراه‌بانک و اینترنت‌بانک", listOf("همراه بانک", "همراه‌بانک", "اینترنت بانک", "اینترنت‌بانک", "ورود به برنامه", "فعال سازی", "فعال‌سازی", "نصب برنامه"),
            "برای رفع مشکل، ابتدا نسخه برنامه و مرحله بروز خطا را مشخص می‌کنیم و سپس فقط از نشانی‌ها و مسیرهای رسمی بانک اقدام می‌کنیم. برنامه را از لینک ناشناس نصب نکنید و رمز یا کد یک‌بارمصرف را در اختیار تماس‌گیرنده قرار ندهید.",
            listOf("مشکل در نصب، فعال‌سازی، ورود یا انجام تراکنش است؟", "گوشی یا برنامه اخیراً به‌روزرسانی شده است؟", "متن خطا چیست؟ کدهای محرمانه را ارسال نکنید.")),
        Rule("کارتخوان و درگاه", listOf("کارتخوان", "پوز", "پایانه فروش", "درگاه پرداخت", "پذیرنده", "تسویه پذیرنده", "شاپرک"),
            "برای بررسی پذیرندگی باید وضعیت پرونده، نوع فعالیت، پایانه یا درگاه، حساب تسویه و وضعیت تراکنش‌ها کنترل شود. زمان تسویه، هزینه و مدارک را فقط بر اساس قرارداد و ضوابط جاری اعلام می‌کنم تا انتظار نادرست ایجاد نشود.",
            listOf("درخواست جدید است یا پایانه/درگاه فعال دارید؟", "مشکل مربوط به تراکنش، تسویه یا نصب دستگاه است؟", "شناسه پذیرنده را فقط در سامانه داخلی بررسی کنید و اینجا ننویسید.")),
        Rule("کارمزد و هزینه", listOf("کارمزد", "هزینه", "مبلغ کسر", "کسر شده", "تعرفه", "هزینه انتقال"),
            "حق دارید بدانید مبلغ کسرشده بابت چه خدمتی بوده است. نوع تراکنش، تاریخ و شرح ثبت‌شده را در گردش حساب و تعرفه معتبر تطبیق می‌دهیم. بدون مشاهده مستند، علت کسر یا امکان برگشت وجه را قطعی اعلام نمی‌کنم.",
            listOf("کسر وجه بابت چه نوع تراکنشی بوده است؟", "تاریخ و مبلغ را در سامانه داخلی بررسی می‌کنید؟", "شرح تراکنش در گردش حساب چه عنوانی دارد؟")),
        Rule("شکایت و نارضایتی", listOf("شکایت", "ناراضی", "اعتراض", "پیگیری", "جواب ندادید", "تأخیر", "معطلی", "بدقولی"),
            "از تجربه‌ای که داشتید متأسفم. اجازه بدهید موضوع را دقیق ثبت و مسیر رسیدگی را از واحد مسئول پیگیری کنم. برای جلوگیری از وعده غیرواقعی، زمان پاسخ را فقط پس از بررسی فرآیند مربوط اعلام می‌کنم و شماره پیگیری معتبر را در اختیار شما می‌گذارم.",
            listOf("مهم‌ترین مسئله‌ای که می‌خواهید حل شود چیست؟", "قبلاً درخواست یا شکایتی ثبت کرده‌اید؟", "شماره پیگیری را در سامانه داخلی بررسی می‌کنید؛ اطلاعات هویتی را اینجا وارد نکنید.")),
        Rule("امنیت و کلاهبرداری", listOf("کلاهبرداری", "هک", "برداشت غیرمجاز", "تراکنش ناشناس", "لینک مشکوک", "فیشینگ", "سرقت", "سوءاستفاده"),
            "اگر احتمال برداشت غیرمجاز یا افشای اطلاعات وجود دارد، موضوع را فوری از مسیر رسمی بانک و واحد رسیدگی به تراکنش‌های مشکوک پیگیری کنید. روی لینک مشکوک کلیک نکنید و رمز یا کد یک‌بارمصرف را اعلام نکنید. برای اقدام فوری، از شماره و کانال رسمی درج‌شده در وب‌سایت یا پشت کارت بانک استفاده کنید.",
            listOf("آیا تراکنش ناشناس در حساب ثبت شده است؟", "آیا اطلاعات ورود یا رمز یک‌بارمصرف را در اختیار فردی گذاشته‌اید؟", "از مسیر رسمی بانک درخواست مسدودی/پیگیری فوری را بررسی کنید.")),
        Rule("افتتاح حساب و مدارک", listOf("افتتاح حساب", "حساب باز", "مدارک", "احراز هویت", "کد ملی", "شناسه شهاب"),
            "برای افتتاح یا تکمیل حساب باید نوع حساب، وضعیت احراز هویت و مدارک موردنیاز طبق ضوابط روز بررسی شود. فهرست مدارک ممکن است با نوع مشتری و خدمت تفاوت داشته باشد؛ اجازه بدهید چک‌لیست معتبر همان خدمت را بررسی کنم.",
            listOf("حساب برای شخص حقیقی است یا حقوقی؟", "افتتاح حساب جدید است یا تکمیل پرونده؟", "در کدام مرحله پیام نقص مدرک دریافت کرده‌اید؟")),
        Rule("انتقال وجه", listOf("کارت به کارت", "پایا", "ساتنا", "پل", "انتقال وجه", "واریز", "شبا"),
            "برای پیگیری انتقال وجه باید روش انتقال، وضعیت ثبت، تاریخ و رسید تراکنش بررسی شود. زمان واریز و امکان برگشت به روش انتقال و وضعیت بانکی بستگی دارد؛ بدون بررسی رسید و سامانه، زمان قطعی اعلام نمی‌کنم.",
            listOf("انتقال از چه روشی انجام شده است؟", "وضعیت تراکنش موفق، ناموفق یا در انتظار است؟", "رسید یا شماره پیگیری را در سامانه داخلی بررسی کنید؛ اطلاعات کامل حساب را اینجا ننویسید.")),
        Rule("سود و نرخ", listOf("سود", "نرخ سود", "نرخ", "بازده", "درصد"),
            "برای مقایسه منصفانه باید نرخ مؤثر، مدت، شرایط برداشت، مالیات یا هزینه‌های احتمالی و ریسک/تعهدات محصول را کنار هم دید. نرخ معتبر به نوع خدمت و آخرین بخشنامه بستگی دارد؛ من عدد حدسی اعلام نمی‌کنم و آن را از منبع رسمی استعلام می‌کنم.",
            listOf("درباره سود سپرده سؤال دارید یا نرخ تسهیلات؟", "مدت موردنظر شما چقدر است؟", "مقایسه نرخ اسمی مدنظر است یا دریافتی/پرداختی نهایی؟"))
    )

    fun respond(raw: String): OfflineReply {
        val text = normalize(raw)
        if (text.isBlank()) return OfflineReply("عمومی", "پایین", "لطفاً خلاصه حرف مشتری را وارد کنید.", emptyList(), "متنی برای تحلیل وارد نشده است.")
        val matched = rules.map { rule -> rule to rule.keywords.count { normalize(it) in text } }
            .filter { it.second > 0 }.maxByOrNull { it.second }
        if (matched == null) {
            return OfflineReply(
                "عمومی", "پایین",
                "برای اینکه پاسخ اشتباه ندهم، ابتدا درخواست مشتری را به یک موضوع مشخص تبدیل می‌کنم. لطفاً مسئله را با یک جمله روشن کنید. اگر پاسخ به نرخ، مبلغ، شرایط یا زمان‌بندی وابسته است، آن را از سامانه یا بخشنامه معتبر استعلام می‌کنیم و حدس نمی‌زنیم.",
                listOf("مشتری دقیقاً چه کاری می‌خواهد انجام دهد؟", "مشکل در کدام مرحله رخ داده است؟", "چه نتیجه‌ای از بانک انتظار دارد؟"),
                "موضوع به‌طور مطمئن شناسایی نشد؛ سؤال تکمیلی لازم است."
            )
        }
        val rule = matched.first
        val score = matched.second
        val confidence = if (score >= 3) "بالا" else if (score == 2) "متوسط" else "متوسط"
        var reply = rule.reply
        if (text.contains("عصبانی") || text.contains("ناراحت") || text.contains("بی احترامی") || text.contains("افتضاح")) {
            reply = "درک می‌کنم که این اتفاق باعث نارضایتی شما شده است و بابت زحمتی که ایجاد شده متأسفم. " + reply
        }
        if (text.contains("الان") && (text.contains("پول") || text.contains("برداشت") || text.contains("انتقال"))) {
            reply += " چون موضوع به دسترسی یا جابه‌جایی وجه مربوط است، ابتدا وضعیت فعلی تراکنش را بررسی می‌کنیم."
        }
        return OfflineReply(rule.category, confidence, reply, rule.questions, "سناریوی مرتبط پیدا شد؛ جزئیات متغیر باید از سامانه رسمی کنترل شود.")
    }

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .replace('ي', 'ی').replace('ك', 'ک')
        .replace("‌", " ").replace("ۀ", "ه")
        .replace(Regex("\\s+"), " ").trim()
}
