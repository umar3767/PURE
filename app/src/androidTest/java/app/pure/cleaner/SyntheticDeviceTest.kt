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
    // Keep assertions on the instrumentation thread so a failed check reports its
    // exact assertion instead of crashing the target process on the main thread.
    private fun onUi(block: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync {
            try { block() } catch (t: Throwable) { failure = t }
        }
        failure?.let { throw it }
    }
    private fun capture(name:String, dialog:Boolean=false) {
        instrumentation.waitForIdleSync()
        onUi {
            // Test-only software render of synthetic UI; production FLAG_SECURE stays set.
            assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            val window=if(dialog) {
                val f=MainActivity::class.java.getDeclaredField("confirmation").apply { isAccessible=true }
                (f.get(activity) as android.app.Dialog).window!!
            } else activity.window
            assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            val root=window.decorView
            val content=window.findViewById<View>(android.R.id.content)
            assertNotNull("$name content root",content)
            val views=all(content!!)
            // Save the frame before assertions; a failure must retain visual evidence.
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val dir=File(activity.filesDir,"qa").apply {mkdirs()}
            File(dir,"$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            if(!dialog) {
                // Pixel proof: the black surface must not be tinted by a focus overlay.
                // Sample the side gutters inside the actual application content.
                val gutterX = (activity.resources.displayMetrics.density * 8).toInt()
                var black = 0; var total = 0
                for(y in root.height/4 until root.height*3/4 step 4) {
                    for(x in intArrayOf(gutterX,root.width-1-gutterX)) {
                        if(bitmap.getPixel(x,y) == android.graphics.Color.BLACK) black++
                        total++
                    }
                }
                bitmap.recycle()
                assertTrue("$name background: $black/$total pure black gutter pixels", total > 0 && black * 100 >= total * 98)
            } else bitmap.recycle()
            val scrolls=views.filter {it is android.widget.ScrollView || it is android.widget.HorizontalScrollView}
            assertTrue("$name contains scroll containers: ${scrolls.map { it.javaClass.name+":"+it.id }}",scrolls.isEmpty())
            for(b in views.filterIsInstance<Button>().filter {it.isShown}) {
                val rect=android.graphics.Rect();assertTrue("$name visible action: ${b.text}",b.getGlobalVisibleRect(rect))
                assertEquals("$name unclipped action: ${b.text}",b.height,rect.height())
                assertEquals("$name unclipped width: ${b.text}",b.width,rect.width())
                assertTrue("$name touch size: ${b.text}",b.height>=48*activity.resources.displayMetrics.density)
            }
            val graphs=views.filterIsInstance<app.pure.cleaner.ui.PrecisionView>()
            for(graph in graphs) {
                val area=android.graphics.Rect()
                if(!graph.getGlobalVisibleRect(area)) continue
                for(t in views.filterIsInstance<TextView>().filter {it.isShown && it.text.isNotEmpty()}) {
                    val tr=android.graphics.Rect()
                    if(t.getGlobalVisibleRect(tr)) assertFalse("Graphic overlaps text: ${t.text}",android.graphics.Rect.intersects(area,tr))
                }
            }
        }
    }
    fun testScreensAndRealCyrillicFont() {
        onUi { invoke("setup") }
        capture("AUTH")
        onUi {
            val fields=all(activity.window.decorView).filterIsInstance<android.widget.EditText>().filter {it.isShown}
            if(fields.size==2) {
                assertEquals(fields[0].width,fields[1].width)
                assertEquals(fields[0].height,fields[1].height)
            }
            invoke("home",false)
        }
        capture("HOME")
        onUi {
            val buttons=all(activity.window.decorView).filterIsInstance<Button>()
            assertEquals(listOf("Полная проверка","Быстрая проверка"),buttons.map {it.text.toString()})
            assertEquals(buttons[0].height,buttons[1].height)
            assertEquals(buttons[0].width,buttons[1].width)
            assertFalse("Synthetic QUICK must be disabled",buttons[1].isEnabled)
            // Capture enabled controls without authorizing real operations.
            buttons.forEach { it.isEnabled=true; it.setOnClickListener(null) }
        }
        capture("HOME_ENABLED")
        onUi {
            invoke("progress","FULL_SCAN")
            val metrics=all(activity.window.decorView).filterIsInstance<TextView>().filter {it.javaClass.simpleName=="PrecisionNumber"}
            assertEquals(2,metrics.size)
            metrics[0].text="100000"; metrics[1].text="999"
        }
        capture("SCAN")
        onUi {
            val metrics=all(activity.window.decorView).filterIsInstance<TextView>().filter {it.javaClass.simpleName=="PrecisionNumber"}
            assertEquals(metrics[0].textSize,metrics[1].textSize,0.01f)
            val stop=all(activity.window.decorView).filterIsInstance<Button>().single { it.text.toString()=="Остановить" }
            stop.performClick()
            assertFalse(stop.isEnabled)
            assertTrue(all(activity.window.decorView).filterIsInstance<TextView>().any {it.text.toString()=="STOPPING"})
        }
        val c=Candidate(999,1,1,ChatKind.PRIVATE,1,0,"synthetic","run")
        onUi {
            val info=TelegramGateway.HomeState(Saved(),DeleteConsent(999,listOf(c)),null,0)
            invoke("scanResult",ScanResult(Outcome.DONE,Counts(checked=100,matched=1)),info)
        }
        capture("RESULT")
        onUi { invoke("confirmDelete") }
        capture("CONFIRM",true)
        onUi {
            val f=MainActivity::class.java.getDeclaredField("confirmation").apply { isAccessible=true }
            val dialog=f.get(activity) as android.app.Dialog
            val buttons=all(dialog.window!!.decorView).filterIsInstance<Button>()
            assertEquals(listOf("Отмена","Удалить"),buttons.filter {it.isShown}.map {it.text.toString()})
            assertTrue(all(dialog.window!!.decorView).filterIsInstance<TextView>().any {
                it.text.toString().contains("1 найденных сообщений для всех") && it.text.toString().contains("необратимо")
            })
            buttons.single {it.text.toString()=="Отмена"}.performClick()
            val font=activity.resources.getFont(R.font.terminus)
            val p=android.graphics.Paint().apply {typeface=font;textSize=32f}
            for(cyrillic in listOf("Ё","ё","Й","й","А","я")) assertTrue(p.hasGlyph(cyrillic))
            assertEquals(p.measureText("П"),p.measureText("I"),0.01f)
            val bold=activity.resources.getFont(R.font.terminus_bold)
            val b=android.graphics.Paint().apply {typeface=bold;textSize=32f}
            for(cyrillic in listOf("Ё","ё","Й","й","А","я")) assertTrue(b.hasGlyph(cyrillic))
            assertEquals(b.measureText("П"),b.measureText("I"),0.01f)
            assertTrue("Real bold font weight",bold.isBold)
            invoke("progress","DELETE")
        }
        capture("DELETE_PROGRESS")
        onUi {invoke("showDeleteResult",DeleteResult(Outcome.DONE,deleted=3,skipped=1))}
        capture("DELETE_RESULT")
        onUi {
            val empty=TelegramGateway.HomeState(Saved(),DeleteConsent(999,emptyList()),null,0)
            invoke("scanResult",ScanResult(Outcome.DONE,Counts()),empty)
            val delete=all(activity.window.decorView).filterIsInstance<Button>().single {it.text.toString()=="Удалить найденное"}
            assertFalse("Empty protected queue cannot be deleted",delete.isEnabled)
        }
        capture("RESULT_EMPTY")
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
