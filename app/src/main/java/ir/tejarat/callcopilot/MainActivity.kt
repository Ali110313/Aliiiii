package ir.tejarat.callcopilot

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { BankCallAssistantScreen() } }
    }
}

@Composable
private fun BankCallAssistantScreen() {
    val context = LocalContext.current
    var customerText by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("متن یا خلاصه صحبت مشتری را وارد کنید و «تحلیل و پیشنهاد پاسخ» را بزنید.") }
    var category by remember { mutableStateOf("در انتظار متن") }
    var confidence by remember { mutableStateOf("—") }
    var status by remember { mutableStateOf("آماده · بدون ضبط یا ارسال صدای تماس") }
    var questions by remember { mutableStateOf(emptyList<String>()) }

    fun analyze() {
        if (customerText.isBlank()) {
            status = "ابتدا متن یا خلاصه صحبت مشتری را وارد کنید."
            return
        }
        val result = ImprovedOfflineBankAssistant.respond(customerText)
        answer = result.reply
        category = result.category
        confidence = result.confidence
        questions = result.questions
        status = result.status
    }

    val examples = listOf(
        "تسهیلات ممتاز" to "مشتری درباره شرایط تسهیلات ممتاز سؤال دارد.",
        "باجت" to "مشتری می‌خواهد درباره باجت و اعتبار خرید اطلاعات بگیرد.",
        "همراه‌بانک" to "مشتری برای فعال‌سازی یا کار با همراه‌بانک مشکل دارد.",
        "کارت‌خوان" to "مشتری درباره دستگاه کارت‌خوان و تراکنش‌های آن سؤال دارد.",
        "نارضایتی" to "مشتری از تأخیر در رسیدگی ناراضی است و پیگیری می‌خواهد."
    )

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "همراه تماس تجارت",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Right
            )
            Text("دستیار یک‌گوشی برای تماس‌های مراقبت از مشتری", style = MaterialTheme.typography.bodyMedium)

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("محدودیت فنی مهم", fontWeight = FontWeight.Bold)
                    Text("در اندروید ۱۲، برنامه عادی نمی‌تواند صدای دوطرف تماس سیم‌کارت را هم‌زمان با تماس دریافت کند. این برنامه تماس را ضبط یا شنود نمی‌کند. هنگام مکالمه، نکته یا سؤال مشتری را کوتاه تایپ کنید؛ می‌توانید متن آماده‌شده را از برنامه تلفن یا یادداشت‌ها کپی و اینجا جای‌گذاری کنید.")
                }
            }

            Text("شروع سریع", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                examples.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { (label, sample) ->
                            OutlinedButton(
                                onClick = { customerText = sample; status = "نمونه «$label» درج شد؛ برای دریافت پاسخ تحلیل را بزنید." },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                            ) { Text(label) }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            Text("متن یا خلاصه صحبت مشتری", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = customerText,
                onValueChange = { customerText = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp),
                placeholder = { Text("مثلاً: مشتری می‌پرسد برای تسهیلات ممتاز چه شرایطی لازم است؟") },
                minLines = 5
            )
            Button(onClick = { analyze() }, modifier = Modifier.fillMaxWidth()) {
                Text("تحلیل و پیشنهاد پاسخ")
            }
            OutlinedButton(
                onClick = {
                    customerText = ""
                    answer = "متن یا خلاصه صحبت مشتری را وارد کنید و «تحلیل و پیشنهاد پاسخ» را بزنید."
                    category = "در انتظار متن"
                    confidence = "—"
                    questions = emptyList()
                    status = "برای مشتری بعدی آماده است."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("شروع مشتری بعدی / پاک‌کردن") }

            Text("وضعیت: $status", style = MaterialTheme.typography.bodySmall)
            Divider()
            Text("پاسخ پیشنهادی", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = {}, label = { Text("موضوع: $category") })
                AssistChip(onClick = {}, label = { Text("اطمینان: $confidence") })
            }
            Card {
                Column(Modifier.padding(14.dp)) {
                    Text(answer, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (questions.isNotEmpty()) {
                Text("سؤال‌های تکمیلی برای ادامه مکالمه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                questions.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
            Button(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("پاسخ پیشنهادی بانک", answer))
                    status = "پاسخ پیشنهادی کپی شد."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("کپی پاسخ برای استفاده در تماس") }

            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("حریم خصوصی و دقت", fontWeight = FontWeight.Bold)
                    Text("متن واردشده در این نسخه به سرور ارسال نمی‌شود. نام، کد ملی، شماره حساب، شماره کارت، رمز، رمز پویا و اطلاعات محرمانه مشتری را وارد نکنید. پاسخ‌های برنامه قاعده‌محورند، نه نظر قطعی بانک؛ نرخ، سقف، مدارک، کارمزد و شرایط روز را پیش از اعلام از سامانه و بخشنامه معتبر بررسی کنید.")
                }
            }
        }
    }
}
