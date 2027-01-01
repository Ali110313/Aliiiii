package ir.tejarat.callcopilot

import java.util.Locale

/** Deterministic intent-aware offline interpretation layer; not a generative AI model. */
object ImprovedOfflineBankAssistant {
    fun respond(raw: String): OfflineReply {
        val text = normalize(raw)
        if (text.isBlank()) return OfflineBankAssistant.respond(raw)

        val hasMomtaz = hasAny(text, "طرح ممتاز", "ممتاز")
        val hasPos = hasAny(text, "پوز", "کارتخوان", "کارت خوان", "پایانه فروش") ||
            (hasMomtaz && hasAny(text, "دستگاه پست", "دستگاه کارت", "دستگاه"))
        val hasLoanIntent = hasAny(text, "وام", "تسهیلات", "چقدر میده", "چقدر میدهد", "چقدر میدن", "جواب بده", "بده", "دریافت کنم", "میگیرم", "می توانم بگیرم")
        val amount = extractAmount(text)

        if (hasMomtaz && hasPos) {
            val amountText = amount?.let { "شما مبلغ/گردش حدود ${formatNumber(it)} تومان را مطرح کرده‌اید. " }.orEmpty()
            val reply = if (hasLoanIntent || amount != null) {
                "اگر منظورتان دریافت تسهیلات از طرح ممتاز بر مبنای گردش دستگاه کارتخوان (پوز) است، ابتدا باید مشخص شود مبلغی که فرمودید گردش فروش است یا موجودی/سپرده، و این گردش مربوط به چه بازه‌ای است. ${amountText}صرفِ داشتن دستگاه پوز یا اعلام یک رقم گردش، به‌تنهایی مبلغ تسهیلات قابل پرداخت را مشخص نمی‌کند. باید ضوابط جاری طرح ممتاز، حساب متصل به پذیرندگی، نحوه محاسبه امتیاز، دوره گردش، وضعیت حساب و شرایط ضمانت از سامانه و بخشنامه معتبر بانک بررسی شود. بعد از استعلام می‌توان مبلغ احتمالی و شرایط را دقیق اعلام کرد؛ فعلاً عدد قطعی یا وعده پرداخت نمی‌دهم."
            } else {
                "متوجه شدم سؤال درباره ارتباط دستگاه کارتخوان (پوز) با طرح ممتاز است. برای اینکه مسیر درست را توضیح بدهم، بفرمایید هدفتان دریافت تسهیلات بر اساس گردش پوز است یا اطلاع از نحوه محاسبه امتیاز طرح؟"
            }
            return OfflineReply(
                category = "تسهیلات طرح ممتاز مبتنی بر گردش پوز",
                confidence = if (amount != null && hasLoanIntent) "بالا برای تشخیص موضوع" else "متوسط؛ نیازمند تکمیل",
                reply = reply,
                questions = listOf(
                    "مبلغی که گفتید گردش فروش دستگاه پوز در هر ماه است یا مجموع گردش چند ماه؟",
                    "حساب متصل به دستگاه پوز در بانک تجارت است؟",
                    "منظورتان این است که با این گردش چه مبلغ تسهیلاتی می‌توانید دریافت کنید؟"
                ),
                status = "موضوع طرح ممتاز و دستگاه پوز شناسایی شد؛ مبلغ تسهیلات فقط با بررسی ضوابط جاری و اطلاعات حساب در سامانه رسمی قابل تعیین است."
            )
        }

        if (hasMomtaz && hasAny(text, "دستگاه", "پست", "پوز")) {
            return OfflineReply(
                category = "طرح ممتاز و دستگاه پوز",
                confidence = "پایین؛ نیازمند روشن‌سازی",
                reply = "متوجه شدم صحبت درباره طرح ممتاز و دستگاه پوز است، اما مشخص نیست سؤال درباره تسهیلات مبتنی بر گردش کارتخوان است یا موضوع دیگری. برای جلوگیری از راهنمایی اشتباه، ابتدا منظور مشتری را روشن کنید.",
                questions = listOf(
                    "آیا مشتری می‌خواهد بر اساس گردش دستگاه پوز تسهیلات بگیرد؟",
                    "رقم اعلام‌شده گردش ماهانه است یا مبلغ تسهیلات درخواستی؟"
                ),
                status = "عبارت مبهم است؛ پاسخ قطعی ساخته نشد."
            )
        }
        return OfflineBankAssistant.respond(raw)
    }

    private fun normalize(input: String): String {
        var s = input.lowercase(Locale.ROOT)
            .replace('ي', 'ی').replace('ك', 'ک')
            .replace('۰', '0').replace('۱', '1').replace('۲', '2')
            .replace('۳', '3').replace('۴', '4').replace('۵', '5')
            .replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
            .replace('٠', '0').replace('١', '1').replace('٢', '2')
            .replace('٣', '3').replace('٤', '4').replace('٥', '5')
            .replace('٦', '6').replace('٧', '7').replace('٨', '8').replace('٩', '9')
            .replace("‌", " ").replace("ۀ", "ه")
        s = s.replace(Regex("[،؛,:.!؟?()\\[\\]{}]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (s.contains("ممتاز") && (s.contains("دستگاه") || s.contains("کارتخوان"))) {
            s = s.replace("دستگاه پست", "دستگاه پوز").replace("پست دستگاه", "پوز دستگاه")
        }
        return s
    }

    private fun hasAny(text: String, vararg phrases: String): Boolean = phrases.any { text.contains(it) }

    private fun extractAmount(text: String): Long? {
        val match = Regex("(\\d[\\d,\\.]*)(?:\\s*)(میلیون|هزار|میلیارد)?\\s*(?:تومان|تومن)?").find(text) ?: return null
        val number = match.groupValues[1].replace(",", "").replace(".", "").toLongOrNull() ?: return null
        val multiplier = when (match.groupValues[2]) {
            "هزار" -> 1_000L
            "میلیون" -> 1_000_000L
            "میلیارد" -> 1_000_000_000L
            else -> 1L
        }
        return number * multiplier
    }

    private fun formatNumber(value: Long): String = "%,d".format(Locale.US, value)
}
