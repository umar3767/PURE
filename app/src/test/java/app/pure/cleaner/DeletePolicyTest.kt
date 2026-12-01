package app.pure.cleaner
import org.junit.Assert.assertEquals
import org.junit.Test
class DeletePolicyTest {
    @Test fun exhaustivePermissionMatrix() {
        for(kind in ChatKind.entries) for(message in listOf(false,true)) {
            val expected=kind in setOf(ChatKind.PRIVATE,ChatKind.BASIC_GROUP,ChatKind.SUPERGROUP) && message
            assertEquals(expected,DeletePolicy.permits(kind,message))
        }
    }
}
