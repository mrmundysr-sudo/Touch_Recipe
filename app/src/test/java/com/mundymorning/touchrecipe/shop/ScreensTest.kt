package com.mundymorning.touchrecipe.shop

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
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

/** Drives the real activities. Set SCREENSHOT_DIR to also save what each screen looks like. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[34],qualifiers="w393dp-h851dp-xhdpi")
class ScreensTest {
    @After fun reset() {
        GrocerySession.close()
        PlannerSession::class.java.getDeclaredField("planner").apply{isAccessible=true}.set(null,null)
    }
    private fun idle()=shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun views(v:View):Sequence<View> = sequence {
        yield(v)
        if(v is ViewGroup) for(i in 0 until v.childCount) yieldAll(views(v.getChildAt(i)))
    }
    private fun all(a:Activity)=views(a.window.decorView)
    private fun byDescription(a:Activity,d:String)=all(a).first{it.contentDescription?.toString()==d}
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
    private fun main()=Robolectric.buildActivity(ShoppingActivity::class.java).setup().get().also{idle()}

    @Test fun mainListAndAdding() {
        val empty=main()
        shoot(empty,"01-empty")
        empty.finish();reset()
        seed()
        val a=main()
        shoot(a,"02-list")
        val entry=byDescription(a,"Add groceries") as EditText
        entry.setText("tortillas, salsa");byDescription(a,"Add").performClick();idle()
        val core=GrocerySession.open(a)
        assertTrue(core.live().map{it.key}.containsAll(listOf("tortilla","salsa")))
        byDescription(a,"Undo Add / merge").performClick();idle()
        assertTrue(core.live().none{it.key=="salsa"})
        shoot(a,"03-after-undo")
    }

    @Test fun itemSheetStepperRenameAndDelete() {
        seed();val a=main();val core=GrocerySession.open(a)
        all(a).first{it.contentDescription?.startsWith("milk,")==true}.performClick();idle()
        var sheet=ShadowDialog.getLatestDialog()
        shoot(sheet.window!!.decorView,"04-item-sheet",786,1400)
        views(sheet.window!!.decorView).first{it.contentDescription=="One more"}.performClick()
        assertEquals("2 each",core.state.lines.getValue("milk").quantities().display())
        (byText(sheet.window!!.decorView,"Delete").parent.parent as View).performClick();idle()
        assertTrue(core.state.lines.getValue("milk").trashed)
    }

    @Test fun menusSelectionAndShare() {
        seed();val a=main()
        byDescription(a,"More options").performClick();idle()
        shoot(ShadowDialog.getLatestDialog().window!!.decorView,"05-menu",786,1500)
        ShadowDialog.getLatestDialog().dismiss()
        all(a).first{it.contentDescription?.startsWith("milk,")==true}.performLongClick();idle()
        shoot(a,"06-selected")
        byDescription(a,"Delete selected").performClick();idle()
        assertTrue(GrocerySession.open(a).state.lines.getValue("milk").trashed)
        byDescription(a,"Share list").performClick()
        val chooser=shadowOf(a).nextStartedActivity
        @Suppress("DEPRECATION") val send=chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        val text=send.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text,text.contains("Bananas (6)") && !text.contains("Butter"))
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

        for(damaged in listOf("not json","{}",saved.replace("parts","nope"),saved.dropLast(40))) {
            assertTrue(runCatching{Backup.restore(app,damaged)}.isFailure)
        }
        GrocerySession.close()
        assertTrue(GrocerySession.open(app).live().isEmpty())

        assertEquals(5000L,Backup.restore(app,saved));GrocerySession.close()
        assertEquals(before.lines.keys,GrocerySession.open(app).state.lines.keys)
        assertEquals(before.dates,GrocerySession.open(app).state.dates)
        assertEquals("Corner Market",PlannerSession.open(app).stores().single().name)
        assertEquals("Coffee 1 off",wallet.read().single().title)
        assertEquals(3L,wallet.image(coupon).length())
    }

    @Test fun rotationKeepsSelectionAndDraft() {
        seed()
        val controller=Robolectric.buildActivity(ShoppingActivity::class.java).setup();idle()
        val first=controller.get()
        (byDescription(first,"Add groceries") as EditText).setText("half typed")
        all(first).first{it.contentDescription?.startsWith("milk,")==true}.performLongClick();idle()
        controller.recreate();idle()
        val again=controller.get()
        assertEquals("half typed",(byDescription(again,"Add groceries") as EditText).text.toString())
        assertTrue(all(again).filterIsInstance<TextView>().any{it.text.toString()=="Check off · 1"})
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

    /** Android 16 no longer asks an app made for it through onBackPressed: every page has to answer the back swipe itself. */
    @Test fun backUnpicksLinesFirstAndThenLeaves() {
        seed();val a=main()
        all(a).first{it.contentDescription?.startsWith("milk,")==true}.performLongClick();idle()
        fun picking()=all(a).any{it.contentDescription?.toString()=="Delete selected"&&it.isShown}
        assertTrue("a long press picks the line",picking())
        a.onBackPressedDispatcher.onBackPressed();idle()
        assertTrue("still on the list",!a.isFinishing)
        assertTrue("nothing is picked any more",!picking())
        a.onBackPressedDispatcher.onBackPressed();idle();assertTrue(a.isFinishing)
        for(c in listOf(ShoppingActivity::class.java,ImportActivity::class.java,CouponActivity::class.java,ScanActivity::class.java,ShareActivity::class.java))
            assertTrue(c.simpleName,c.declaredMethods.none{it.name=="onBackPressed"})
    }

    @Test fun otherScreensOpen() {
        seed()
        val coupons=Robolectric.buildActivity(CouponActivity::class.java).setup().get();idle()
        shoot(coupons,"08-coupons")
        val scan=Robolectric.buildActivity(ScanActivity::class.java).setup().get();idle()
        shoot(scan,"09-scan")
        val receipt=Robolectric.buildActivity(ScanActivity::class.java,Intent().putExtra("receipt",true)).setup().get();idle()
        byText(receipt.window.decorView,"Enter purchase manually").performClick();idle()
        shoot(ShadowDialog.getLatestDialog().window!!.decorView,"10-receipt-review",786,1500)
        val web=Robolectric.buildActivity(ImportActivity::class.java,Intent().putExtra("virtual",true)).setup().get();idle()
        shoot(web,"11-browser")
    }

    @Test @Config(qualifiers="w393dp-h851dp-night-xhdpi") fun darkMode() {
        seed();val a=main()
        shoot(a,"12-dark")
        all(a).first{it.contentDescription?.startsWith("milk,")==true}.performClick();idle()
        shoot(ShadowDialog.getLatestDialog().window!!.decorView,"13-dark-sheet",786,1400)
    }

    /** A list left in the old weekly grocery table shows up the first time the new list is opened. */
    @Test fun anEarlierWeeklyListMovesOverAndRecipeRowsSayWhatTheyAreFor() {
        val app=RuntimeEnvironment.getApplication() as com.mundymorning.touchrecipe.TouchRecipeApplication
        app.container.prefs.shoppingMigrated=false
        kotlinx.coroutines.runBlocking {
            app.container.db.grocery().upsert(com.mundymorning.touchrecipe.data.GroceryEntity("old","2026-12-21","Old flour","2 cups","pantry",false,0,"",false,false,"[]"))
        }
        val recipe=com.mundymorning.touchrecipe.core.model.Recipe(id="r",title="Tomato Soup",servings=4,
            ingredients=listOf(com.mundymorning.touchrecipe.core.model.Ingredient("a","6 tomatoes"),com.mundymorning.touchrecipe.core.model.Ingredient("b","1 onion")))
        RecipeShopping.add(GrocerySession.open(app),recipe,null)
        val a=main()
        val until=System.currentTimeMillis()+10000
        while(System.currentTimeMillis()<until && GrocerySession.open(a).live().none{it.label=="Old flour"}) { Thread.sleep(50);idle() }
        idle()
        assertTrue(all(a).filterIsInstance<TextView>().any{it.text.toString()=="Old flour"})
        assertTrue(all(a).filterIsInstance<TextView>().any{it.text.toString()=="For Tomato Soup"})
        shoot(a,"recipes-on-list")
    }
}
