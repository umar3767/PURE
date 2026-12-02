package app.pure.cleaner

import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Button
import android.view.WindowManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.database.sqlite.SQLiteDatabase
import app.pure.cleaner.scan.*
import java.io.File

/** Runs only in clean synthetic emulator. No credentials, auth or mutation backend. */
@Suppress("DEPRECATION")
class SyntheticDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    override fun setUp() {
        super.setUp()
        // ActivityInstrumentationTestCase2 launches synchronously: initialize off the UI thread.
        activity
    }
    private fun invoke(name:String,vararg args:Any) {
        val method=MainActivity::class.java.declaredMethods.single {it.name==name}
        method.isAccessible=true;method.invoke(activity,*args)
    }
    private fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup) (0 until v.childCount).flatMap {all(v.getChildAt(it))} else emptyList()
    private fun capture(name:String) {
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            // Test-only software render of synthetic UI; production FLAG_SECURE stays set.
            assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            val root=activity.window.decorView
            val views=all(root)
            assertTrue(views.none {it is android.widget.ScrollView || it is android.widget.HorizontalScrollView})
            for(b in views.filterIsInstance<Button>().filter {it.visibility==View.VISIBLE}) {
                val rect=android.graphics.Rect();assertTrue("Visible action: ${b.text}",b.getGlobalVisibleRect(rect))
                assertEquals("Unclipped action: ${b.text}",b.height,rect.height())
            }
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val dir=File(activity.filesDir,"qa").apply {mkdirs()}
            File(dir,"$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    fun testScreensAndRealCyrillicFont() {
        instrumentation.runOnMainSync { invoke("home",false) }
        capture("HOME")
        instrumentation.runOnMainSync {
            val buttons=all(activity.window.decorView).filterIsInstance<Button>()
            assertEquals(listOf("Полная проверка","Быстрая проверка"),buttons.map {it.text.toString()})
            assertEquals(buttons[0].height,buttons[1].height)
            invoke("progress","FULL_SCAN")
        }
        capture("SCAN")
        val c=Candidate(999,1,1,ChatKind.PRIVATE,1,0,"synthetic","run")
        instrumentation.runOnMainSync {
            val info=TelegramGateway.HomeState(Saved(),DeleteConsent(999,listOf(c)),null,0)
            invoke("scanResult",ScanResult(Outcome.DONE,Counts(checked=100,matched=1)),info)
        }
        capture("RESULT")
        instrumentation.runOnMainSync {
            val font=activity.resources.getFont(R.font.terminus)
            val p=android.graphics.Paint().apply {typeface=font;textSize=32f}
            for(cyrillic in listOf("Ё","ё","Й","й","А","я")) assertTrue(p.hasGlyph(cyrillic))
            assertEquals(p.measureText("П"),p.measureText("I"),0.01f)
            invoke("progress","DELETE")
        }
        capture("DELETE_PROGRESS")
        instrumentation.runOnMainSync {invoke("showDeleteResult",DeleteResult(Outcome.DONE,deleted=3,skipped=1))}
        capture("DELETE_RESULT")
    }
    fun testEncryptedQueueMigrationIsolationAndCorruption() {
        val context=instrumentation.targetContext
        val dbFile=File(context.noBackupFilesDir,"pure-v2.db")
        context.getSharedPreferences("encrypted_local",0).edit().clear().commit()
        SecureStore(context).put("scan_v1_701_PREVIEW","legacy".toByteArray())
        dbFile.delete()
        CandidateDatabase(context).use { db ->
            assertNull(db.load(701,Action.PREVIEW).success)
            val chat=ChatRef(123,"",ChatKind.PRIVATE)
            val m=ScanMessage(456,10,0,"synthetic-private-content")
            db.stage(701,chat,m);db.stage(701,chat,m)
            db.save(701,Action.PREVIEW,Saved(Checkpoint(10,setOf(123)),null))
            assertEquals(1,db.candidates(701).size);assertEquals(1L,db.committedCandidateTotal());assertTrue(db.candidates(702).isEmpty())
            val c=db.candidates(701).single();db.update(c.copy(status="IN_FLIGHT"))
        }
        CandidateDatabase(context).use { db ->
            assertTrue(db.candidates(701).isEmpty());assertEquals(1L,db.uncertain(701))
            assertEquals(10L,db.load(701,Action.PREVIEW).success!!.time)
            db.stage(701,ChatRef(123,"",ChatKind.PRIVATE),ScanMessage(456,10,0,"synthetic-private-content"))
            db.save(701,Action.PREVIEW,Saved(Checkpoint(10,setOf(123)),null))
            assertTrue(db.candidates(701).isEmpty())
        }
        assertEquals("legacy",String(SecureStore(context).get("scan_v1_701_PREVIEW")!!))
        assertFalse(String(dbFile.readBytes(),Charsets.ISO_8859_1).contains("synthetic-private-content"))
        SQLiteDatabase.openDatabase(dbFile.path,null,SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE records SET payload=x'000000' WHERE category='state'")
        }
        var rejected=false
        CandidateDatabase(context).use {db -> try {db.load(701,Action.PREVIEW)} catch(_:Exception) {rejected=true}}
        assertTrue(rejected)
        dbFile.delete()
    }

    fun testPageRollbackAndUnsupportedSchema() {
        val context=instrumentation.targetContext
        val dbFile=File(context.noBackupFilesDir,"pure-v2.db")
        check(dbFile.delete() || !dbFile.exists())
        try {
            CandidateDatabase(context).use { db ->
                db.save(803,Action.PREVIEW,Saved(Checkpoint(10,setOf(123)),null))
            }
            SQLiteDatabase.openDatabase(dbFile.path,null,SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("CREATE TRIGGER qa_reject_state BEFORE INSERT ON records WHEN NEW.category='state' BEGIN SELECT RAISE(ABORT,'synthetic write failure'); END")
            }
            CandidateDatabase(context).use { db ->
                db.stage(803,ChatRef(123,"",ChatKind.PRIVATE),ScanMessage(456,11,0,"synthetic"))
                var rejected=false
                try { db.save(803,Action.PREVIEW,Saved(Checkpoint(11,setOf(123)),null)) }
                catch (_: Exception) { rejected=true }
                assertTrue("Injected checkpoint failure must propagate",rejected)
                assertTrue("Candidate transaction must roll back",db.candidates(803).isEmpty())
                assertEquals(10L,db.load(803,Action.PREVIEW).success!!.time)
            }
            SQLiteDatabase.openDatabase(dbFile.path,null,SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.version=99
            }
            var unsupported=false
            try { CandidateDatabase(context).use { } } catch (_: IllegalArgumentException) { unsupported=true }
            assertTrue("Unknown schema must fail closed",unsupported)
            SQLiteDatabase.openDatabase(dbFile.path,null,SQLiteDatabase.OPEN_READWRITE).use { db ->
                assertEquals(99,db.version)
            }
        } finally {
            dbFile.delete()
        }
    }
}
