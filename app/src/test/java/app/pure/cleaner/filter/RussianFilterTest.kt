package app.pure.cleaner.filter

import org.junit.Assert.*
import org.junit.Test

class RussianFilterTest {
    @Test fun rejectsDirectAndInflected() {
        val examples = listOf("блять","пиздец","нахуй","охуенно","заебался","ебаный","пиздеть","сука","мудак","долбоёб","гандон","шлюха","говно","жопа","обосрался","пидорас","идиот","дебил","мразь","секс","порно","минет","хрен","блин","пипец")
        examples.forEach { assertTrue(it, RussianFilter.inspect(it).reject) }
    }
    @Test fun rejectsEvasion() {
        val examples = listOf("ХУЙ","бляяяя","пиздeц","пизд3ц","6лять","п и з д е ц","х.у.й","с_у_к_а","бл***","ху***","пиз***","п*здец","пиз\u200bдец","ｘｙй","blyat","pizdec","nahuy","suka","mudak","pidor","хз","пздц","пнх","пошёл ты","твою мать","иди на х")
        examples.forEach { assertTrue(it, RussianFilter.inspect(it).reject) }
    }
    @Test fun preservesCommonInnocentWords() {
        val examples = listOf("","   ","Привет, как дела?","учебник","учеба","хлеб","хлебный","лебедь","небо","ребенок","рубеж","колебания","гребень","зебра","потребление","художник","худой","Херсон","херувим","мандарин","мандат","педикюр","сукно","суконный","сучок","сучки","страх","страхование","песок","пешеход","мудрость","благодарю","близкий","2026","https://example.org","hello world")
        examples.forEach { assertFalse(it, RussianFilter.inspect(it).reject) }
    }
    @Test fun returnsOnlyReasonAndDecision() {
        val result = RussianFilter.inspect("Вот это пиздец")
        assertTrue(result.reject)
        assertNotNull(result.reason)
        assertFalse(result.toString().contains("пиздец"))
        assertNull(RussianFilter.inspect("Здравствуйте").reason)
    }
    @Test(timeout=15000) fun unicodeStressDoesNotThrow() {
        val random=kotlin.random.Random(92)
        val alphabet="абвгдежзийклмнопрстуфхцчшщэюяabcdefghijklmnopqrstuvwxyz0123456789 🧪_-*\u200b"
        repeat(1000) {
            val input=buildString { repeat(random.nextInt(0,160)) { append(alphabet[random.nextInt(alphabet.length)]) } }
            RussianFilter.inspect(input)
        }
        assertTrue(RussianFilter.inspect("а".repeat(4096)+" идиот").reject)
    }
    @Test(timeout=10000) fun boundedPerformanceSmokeTest() {
        val clean = "Сегодня обычный день. Учебник и тетрадь. ".repeat(100)
        repeat(60) { assertFalse(RussianFilter.inspect(clean).reject) }
        assertTrue(RussianFilter.inspect(clean+" пиздец").reject)
    }
}
