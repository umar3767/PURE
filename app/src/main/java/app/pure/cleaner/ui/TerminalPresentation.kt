package app.pure.cleaner.ui

import app.pure.cleaner.scan.*

/** Presentation only; values are taken from actual scan events, never estimated. */
object TerminalPresentation {
    fun elapsed(ms:Long):String {
        val seconds=ms.coerceAtLeast(0)/1000
        return java.lang.String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60)
    }
    fun deltas(old:Counts,new:Counts):List<String> = buildList {
        if(new.matched>old.matched) add("[ MATCH ] +"+(new.matched-old.matched))
        if(new.deleted>old.deleted) add("[ DELETE ] +"+(new.deleted-old.deleted))
        if(new.skipped>old.skipped) add("[ SKIP ] +"+(new.skipped-old.skipped))
        if(new.visited>old.visited) add("[ READ ] "+new.visited)
    }
    fun mode(mode:ScanMode)=when(mode){
        ScanMode.FULL -> "Полная проверка"
        ScanMode.QUICK -> "Быстрая проверка"
    }
    fun outcome(outcome:Outcome)=when(outcome){
        Outcome.DONE -> "[ DONE ] Проверка завершена"
        Outcome.STOPPED -> "[ STOP ] Проверка остановлена"
        Outcome.FAILED -> "[ ERROR ] Проверка не завершена"
    }
    fun event(operation:String):String?=when(operation){
        "LIST" -> "[ INIT ] Получение списка чатов"
        "CHAT" -> "[ SCAN ] Проверка чата"
        "PAGE" -> null
        "CHAT_DONE" -> "[ OK ] Чат проверен"
        "CHAT_ERROR" -> "[ WARN ] Чат недоступен"
        else -> null
    }
    fun metrics(c:Counts,failed:Boolean=false):List<Pair<String,Long>> = listOf(
        "Чатов завершено" to c.chats.toLong(),
        "Просмотрено" to c.visited,
        "Проверено фильтром" to c.checked,
        "Найдено" to c.matched,
        "Кандидаты (оценка)" to c.wouldDelete,
        "Удалено" to c.deleted,
        "Пропущено" to c.skipped,
        "Ошибки" to (c.errors.toLong()+if(failed && c.errors==0) 1L else 0L)
    )
}
