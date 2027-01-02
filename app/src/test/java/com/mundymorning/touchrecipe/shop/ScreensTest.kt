package com.mundymorning.touchrecipe.shop

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Drives the shopping activities that are made of Android views; the list itself has [ShopPageTest]. Set SCREENSHOT_DIR to also save what each screen looks like. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[34],qualifiers="w393dp-h851dp-xhdpi")
class ScreensTest {
    /** The same dates as in tests/shop.test.mjs. */
    @Test fun aCouponSaysItsLastDayWithTheYearAndWhetherItIsOver() {
        val today=java.time.LocalDate.of(2027,1,1)
        assertEquals(listOf("Expires January 1, 2031","Expires today","Expired yesterday","Expired November 5, 2026"),listOf("2031-01-01","2027-01-01","2026-12-31","2026-11-05").map{lastDay(it,today)})
    }
    @After fun reset() {
        GrocerySession.close()
        PlannerSession::class.java.getDeclaredField("planner").apply{isAccessible=true}.set(null,null)
    }
    private fun idle()=shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun views(v:View):Sequence<View> = sequence {
        yield(v)
        if(v is ViewGroup) for(i in 0 until v.childCount) yieldAll(views(v.getChildAt(i)))
    }
    private fun byText(root:View,t:String)=views(root).filterIsInstance<TextView>().first{it.text.toString()==t}
    private fun shoot(view:View,name:String,width:Int=786,height:Int=1702) {
        val dir=System.getenv("SCREENSHOT_DIR") ?: return
        view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
        view.layout(0,0,width,height)
        idle()
        val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(dir,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    private fun shoot(a:Activity,name:String)=shoot(a.window.decorView,name)

    private fun seed() {
        val core=GrocerySession.open(RuntimeEnvironment.getApplication())
        core.add(Parse.quick("6 bananas, 2 avocados, spinach, sourdough bread, 2 lbs chicken thighs, milk, a dozen eggs, butter, pasta, olive oil, paper towels, coffee"))
        core.staple(setOf("milk","egg","coffee"))
        core.strike("butter",System.currentTimeMillis())
    }

    @Test fun backupRestoresEverythingAndRejectsDamage() {
        seed()
        val app=RuntimeEnvironment.getApplication()
        val core=GrocerySession.open(app)
        PlannerSession.open(app).saveStore(ShopStore("s1","Corner Market","1 Main St"))
        val wallet=CouponStore(app)
        val coupon=Coupon(title="Coffee 1 off")
        wallet.image(coupon).writeBytes(byteArrayOf(1,2,3));wallet.save(coupon)
        val saved=java.io.ByteArrayOutputStream().also{Backup.write(app,5000,it)}.toString("UTF-8")
        val before=core.state
        core.trash(core.state.lines.keys);wallet.delete(coupon);PlannerSession.open(app).deleteStore("s1")
        val mine=Coupon(title="Bread 50 off");wallet.image(mine).writeBytes(byteArrayOf(4));wallet.save(mine)

        for((file,why) in listOf("not json" to "isn’t a shopping-list backup","{}" to "isn’t a shopping-list backup",saved.dropLast(40) to "isn’t a shopping-list backup",
            saved.replace("parts","nope") to "backup is damaged",saved.replace("\"meta\"","\"mete\"") to "backup is damaged")) {
            val said=runCatching{Backup.restore(app,file)}.exceptionOrNull()?.message.orEmpty()
            assertTrue(said,why in said)
        }
        // a picture that can't be stored, as on a full phone: then nothing at all is changed, and that is what the page says
        wallet.image(coupon).apply{mkdirs();java.io.File(this,"x").writeText("x")}
        assertTrue(runCatching{Backup.restore(app,saved)}.isFailure);wallet.image(coupon).deleteRecursively()
        GrocerySession.close()
        assertTrue(GrocerySession.open(app).live().isEmpty());assertEquals("Bread 50 off",wallet.read().single().title)
        assertEquals(1L,wallet.image(mine).length());assertFalse(wallet.image(coupon).exists())
        assertTrue("free space" in inWords(android.database.sqlite.SQLiteFullException("database or disk is full (code 13)"),""))

        assertEquals(5000L,Backup.restore(app,saved));GrocerySession.close()
        assertEquals(before.lines.keys,GrocerySession.open(app).state.lines.keys)
        assertEquals(before.dates,GrocerySession.open(app).state.dates)
        assertEquals("Corner Market",PlannerSession.open(app).stores().single().name)
        assertEquals("Coffee 1 off",wallet.read().single().title)
        assertEquals(3L,wallet.image(coupon).length());assertFalse(wallet.image(mine).exists())
    }

    @Test fun sharedTextIsReviewedThenAdded() {
        val intent=Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,"Grocery list\n\nProduce\n• Limes (4)\n• Cilantro\nhttps://example.com/recipe")
        val a=Robolectric.buildActivity(ShareActivity::class.java,intent).setup().get();idle()
        val d=ShadowDialog.getLatestDialog() as AlertDialog
        shoot(d.window!!.decorView,"07-share",786,900)
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();idle()
        val core=GrocerySession.open(a)
        assertEquals(setOf("lime","cilantro"),core.live().map{it.key}.toSet())
        assertEquals("4 each",core.state.lines.getValue("lime").quantities().display())
    }

    @Test fun aSharedListComesBackWithItsAmounts() {
        val app=RuntimeEnvironment.getApplication();val core=GrocerySession.open(app)
        core.add(Parse.quick("2 lbs ground beef, 6 bananas, milk, 1 gallon apple cider, 2 cups flour"))
        val text=Suggest.shareText(core.live())
        assertTrue(text,"• Ground beef (2 lb)" in text && "• Milk\n" in text+"\n" && "• Apple cider (1 gallon)" in text && "• Flour (2 cups)" in text)
        val before=said(core);core.trash(core.state.lines.keys);core.emptyTrash()
        Robolectric.buildActivity(ShareActivity::class.java,Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text)).setup();idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick();idle()
        assertEquals(before,said(core))
    }
    private fun said(core:GroceryCore)=core.live().map{r->ShopPages.say(r.label,r.portions.first().original,r.quantities().groups).let{it.name.lowercase()+" "+it.amount}}.toSet()

    @Test fun otherScreensOpen() = screens("")
    @Test fun otherScreensOpenInTheEvening() { (RuntimeEnvironment.getApplication() as com.mundymorning.touchrecipe.TouchRecipeApplication).container.prefs.setTheme(com.mundymorning.touchrecipe.data.ThemeMode.DARK); screens("n") }

    private fun screens(kind:String) {
        seed()
        val wallet=CouponStore(RuntimeEnvironment.getApplication())
        for((i,t) in listOf("Coffee \$1 off","20% off fresh bread").withIndex()) { val c=Coupon(title=t,store="Corner Market",expires=if(i==0) java.time.LocalDate.now().plusDays(2).toString() else "");wallet.image(c).writeBytes(com.mundymorning.touchrecipe.ui.jpegBytes(if(i==0) 0xFFB5552B.toInt() else 0xFF5A7A46.toInt()));wallet.save(c) }
        val coupons=Robolectric.buildActivity(CouponActivity::class.java).setup().get();idle()
        shoot(coupons,"${kind}08-coupons")
        val scan=Robolectric.buildActivity(ScanActivity::class.java).setup().get();idle()
        shoot(scan,"${kind}09-scan")
        val receipt=Robolectric.buildActivity(ScanActivity::class.java,Intent().putExtra("receipt",true)).setup().get();idle()
        byText(receipt.window.decorView,"Enter purchase manually").performClick();idle()
        shoot(ShadowDialog.getLatestDialog().window!!.decorView,"${kind}10-receipt-review",786,1500)
        val web=Robolectric.buildActivity(ImportActivity::class.java,Intent().putExtra("virtual",true)).setup().get();idle()
        shoot(web,"${kind}11-browser")
    }
}
