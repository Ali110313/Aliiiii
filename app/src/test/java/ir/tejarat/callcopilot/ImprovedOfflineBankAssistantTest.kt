package ir.tejarat.callcopilot

import org.junit.Assert.assertTrue
import org.junit.Test

class ImprovedOfflineBankAssistantTest {
    @Test
    fun recognizesMarriageLoanAndAvoidsInventingCurrentTerms() {
        val result = ImprovedOfflineBankAssistant.respond("مشتری درباره وام ازدواج سؤال دارد")
        assertTrue(result.category.contains("تسهیلات"))
        assertTrue(result.reply.contains("ضوابط جاری"))
    }

    @Test
    fun numericQuestionDoesNotInventAnAmount() {
        val result = ImprovedOfflineBankAssistant.respond("وام ازدواج چقدر می‌توانم دریافت کنم؟")
        assertTrue(result.reply.contains("عدد قطعی"))
        assertTrue(result.questions.isNotEmpty())
    }

    @Test
    fun recognizesCardSecurityTopic() {
        val result = ImprovedOfflineBankAssistant.respond("برای رمز پویا کارت بانکی مشکل دارم")
        assertTrue(result.category.contains("کارت"))
        assertTrue(result.reply.contains("رمز"))
    }

    @Test
    fun arabicPersianLetterVariantsAreNormalized() {
        val result = ImprovedOfflineBankAssistant.respond("کارتخوان بانک قطع شده است")
        assertTrue(result.category.contains("کارتخوان"))
    }

    @Test
    fun emptyInputRequestsClarification() {
        val result = ImprovedOfflineBankAssistant.respond("   ")
        assertTrue(result.category.contains("روشن"))
    }
}
