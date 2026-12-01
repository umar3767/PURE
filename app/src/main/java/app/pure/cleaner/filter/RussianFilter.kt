package app.pure.cleaner.filter

import java.text.Normalizer
import java.util.Locale

enum class Reason { PROFANITY, INSULT, VULGAR, ABBREVIATION, MASKED, SEPARATED }
data class FilterVerdict(val reject: Boolean, val reason: Reason? = null)

/** Pure, local, deterministic. Never logs or returns message contents. */
object RussianFilter {
    private val invisible = Regex("[\\p{Cf}\\p{Mn}\\p{Me}]")
    private val words = Regex("[\\p{L}\\p{N}]+")
    private val direct = Regex("(?:(?:на|по|за|про|до|от|об|под|вы|пере|при|раз|с|у|в|не|ни|из|недо|ох|рас|вз|без|о|а|обо){0,3})(?:ху[йеяию]|хуйн|пизд|пезд|пизж|еб(?:а|у|и|л|н|е|о|к|т|с|ш)|ебан|ёб|бля(?:д|т|х|ш|н)?|муд(?:ак|ил|оз|ень)|манд(?:а|ав|ов|юк)|залуп|гандон|пид(?:ор|ар|ер|р|рас)|пед(?:ик|ераст)|долбоеб|дроч|шлюх|сука|суч(?:ка|ар|он)|жоп|говн|сран|срать|насра|обосра|засра|посра|ссан|ссать|обосс|перд|хер(?:ня|ов|ак|ач|ить)?|хрен(?:ово|ов|ь|ач)?)[а-я]*")
    private val exact = mapOf(
        Reason.INSULT to setOf("идиот","идиотка","идиоты","дебил","дебилка","дебилы","дебильный","кретин","кретинка","мразь","мразота","тварь","ублюдок","ублюдки","урод","уродина","уроды","чмо","чмошник","лох","лохушка","лошара","мудак","мудаки","гнида","гниды","тупица","тупой","тупая","тупые","шалава","шалавы","проститутка","проститутки","падла","сволочь","сволочи","скотина","гадина","петух","позорище","ничтожество","днище","даун","дегенерат"),
        Reason.VULGAR to setOf("секс","сексуальный","сексуальная","порно","порнуха","эротика","эротический","минет","анал","анальный","кунилингус","оргазм","мастурбация","мастурбировать","сиськи","сиська","членосос","вагина","пенис","трахать","трахаться","трахни","отсоси","соси","сосать","отсос","писюн","пиписька","писька","попа","пипец","капец","блин","бл","бляха","бляхамуха","епт","епта","епть","ебт","ёпт","ёмае","еклмн","ядрить","хрен","фиг","фига","фигня","нифига","офигеть","офигел","офигела","охренеть","нахрен","похрен"),
        Reason.ABBREVIATION to setOf("хз","пзд","пздец","пздц","пзда","пздр","пнх","нх","нах","пох","блть","блт","блят","блд","сук","сцука","сцуко","мля","млять","ипать","ипац","ибать","йоб","йобаный","йопт","ёпт","епт","блеать","пиздес","блыат","пиздабол","ахуеть","ахуенно")
    )
    private val allowed = setOf("херсон","херсонский","херсона","херсонская","херсонской","херувим","херувимы","бляха","бляхи","бляхой","сукно","сукна","суконный","суконная","суконные","суконной","суконного","сучок","сучки","сучка","сучков","мандат","мандаты","мандатный","мандата","мандатами","мандарин","мандарины","мандарина","мандариновый","мандаринов","педикюр","педикюра","педикюром","педикюрный")
        .minus(setOf("бляха","сучка"))
    private val translit = listOf("shch" to "щ","sch" to "щ","yo" to "е","jo" to "е","zh" to "ж","kh" to "х","ts" to "ц","ch" to "ч","sh" to "ш","yu" to "ю","ju" to "ю","ya" to "я","ja" to "я","ye" to "е","iy" to "ий","uy" to "уй","ui" to "уй","yi" to "ый")
    private val latin = mapOf('a' to 'а','b' to 'б','c' to 'с','d' to 'д','e' to 'е','f' to 'ф','g' to 'г','h' to 'х','i' to 'и','j' to 'й','k' to 'к','l' to 'л','m' to 'м','n' to 'н','o' to 'о','p' to 'п','q' to 'к','r' to 'р','s' to 'с','t' to 'т','u' to 'у','v' to 'в','w' to 'в','x' to 'х','y' to 'ы','z' to 'з')
    private val visual = mapOf('a' to 'а','b' to 'в','c' to 'с','e' to 'е','h' to 'н','k' to 'к','m' to 'м','o' to 'о','p' to 'р','t' to 'т','x' to 'х','y' to 'у','0' to 'о','3' to 'з','4' to 'ч','6' to 'б','9' to 'я','1' to 'и','@' to 'а')
    private val masked = listOf(
        Regex("(?<![\\p{L}\\p{N}])(?:бл[\\*#_•…?]+(?:[яьтд]+)?|п(?:[ие][\\*#_•…?]+|[\\*#_•…?]+з)(?:[дц]+[а-я]*)?|пиз[\\*#_•…?]+[а-я]*|х[у][\\*#_•…?]+[а-я]*|[еэ][\\*#_•…?]+б[а-я]*|[еэ]б[\\*#_•…?]+[а-я]*|м[\\*#_•…?]+дак|с[\\*#_•…?]+ка)(?![\\p{L}\\p{N}])")
    )
    private val separatedRoots = listOf("хуй","хуя","хую","пизд","пздц","бляд","блять","ебать","ебан","ебал","сука","мудак","пидор","долбоеб","жопа","говно","шлюха","херня")
        .map { root ->
            val body = root.map { Regex.escape(it.toString()) }.joinToString("[\\s\\p{P}\\p{S}]{0,3}")
            Regex("(?<![\\p{L}\\p{N}])$body[а-я]*(?![\\p{L}\\p{N}])")
        }
    private val phrases = listOf("пошел ты","пошла ты","иди нах","иди на х","иди к черту","пошел к черту","мать твою","твою мать","какого черта","какого хрена","елки палки","елки моталки","сучий сын","сукин сын","сын шлюхи","поиметь тебя","в рот ебал")
        .map { phrase -> Regex("(?<![\\p{L}\\p{N}])" + phrase.split(" ").joinToString("[\\s\\p{P}]+") { Regex.escape(it) } + "(?![\\p{L}\\p{N}])") }

    private fun phonetic(value: String): String {
        var s = value
        for ((a,b) in translit) s = s.replace(a,b)
        return s.map { latin[it] ?: visual[it] ?: it }.joinToString("")
    }
    private fun visualForm(value: String) = value.map { visual[it] ?: it }.joinToString("")
    private fun collapseRuns(word: String): String = buildString(word.length) {
        var previous: Char? = null
        for (ch in word) {
            if (ch != previous) append(ch)
            previous = ch
        }
    }
    private fun classify(word: String): Reason? {
        if (word in allowed || word.startsWith("педикюр") || word.startsWith("мандарин") || word.startsWith("мандат")) return null
        exact.forEach { (reason, set) -> if (word in set) return reason }
        return if (direct.matches(word)) Reason.PROFANITY else null
    }
    fun inspect(text: CharSequence): FilterVerdict {
        if (text.isBlank()) return FilterVerdict(false)
        val original = invisible.replace(Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT), "").replace('ё','е')
        // Independent representations prevent a visual substitution from hiding a phonetic one.
        val forms = sequence {
            yield(original)
            // Pure Cyrillic text needs no transliteration passes. Digits and @ may be masks.
            if (original.any { it in 'a'..'z' || it in '0'..'9' || it=='@' }) {
                val visual=visualForm(original)
                yield(visual)
                yield(phonetic(original))
                yield(phonetic(visual))
            }
        }.distinct()
        for (form in forms) {
            if (masked.any { it.containsMatchIn(form) }) return FilterVerdict(true, Reason.MASKED)
            if (phrases.any { it.containsMatchIn(form) }) return FilterVerdict(true, Reason.VULGAR)
            for (match in words.findAll(form)) {
                val token = match.value
                classify(token)?.let { return FilterVerdict(true, it) }
                val compact = collapseRuns(token)
                if (compact != token) classify(compact)?.let { return FilterVerdict(true, it) }
            }
            // Only run cross-separator matching when a separator actually occurs inside a root.
            for (pattern in separatedRoots) {
                for (match in pattern.findAll(form)) {
                    if (match.value.any { !it.isLetterOrDigit() }) return FilterVerdict(true, Reason.SEPARATED)
                }
            }
        }
        return FilterVerdict(false)
    }
}
