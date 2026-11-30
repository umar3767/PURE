package app.pure.cleaner

import org.junit.Assert.assertEquals
import org.junit.Test

class DeletePolicyTest {
    @Test fun exhaustivePermissionMatrix() {
        for (kind in ChatKind.entries) for (message in listOf(false, true)) for (chat in listOf(false, true)) {
            val expected = kind in listOf(ChatKind.PRIVATE, ChatKind.BASIC_GROUP) && message && chat
            assertEquals("$kind/$message/$chat", expected, DeletePolicy.permits(kind, message, chat))
        }
    }
}
