package app.pure.cleaner.ui

import app.pure.cleaner.scan.*

/** Presentation only; values are taken from actual scan events, never estimated. */
object TerminalPresentation {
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
        else -> null
    }
    fun metrics(c:Counts,failed:Boolean=false):List<Pair<String,Long>> = listOf(
        "Чатов завершено" to c.chats.toLong(),
        "Просмотрено" to c.visited,
        "Проверено фильтром" to c.checked,
        "Найдено" to c.matched,
        "Можно удалить" to c.wouldDelete,
        "Удалено" to c.deleted,
        "Пропущено" to c.skipped,
        "Ошибки завершения" to if(failed) 1L else 0L
    )
}
