package com.mundymorning.touchrecipe

import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.data.RestoreMode
import com.mundymorning.touchrecipe.shop.shopWeek
import com.mundymorning.touchrecipe.shop.shoppingList
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Brings the sample kitchen of kitchen.py into version 1.5.1 with that version's own code, so that compare.py can photograph the same
 * recipes in both versions. Runs with 1.5.1 only (its copy lives in that checkout's androidTest folder).
 */
@RunWith(AndroidJUnit4::class)
class Kitchen151 {
    @Test fun moveIn() = runBlocking<Unit> {
        val app = ApplicationProvider.getApplicationContext<TouchRecipeApplication>(); val c = app.container
        c.prefs.welcomeSeen = true
        val came = c.backup.restore(Uri.fromFile(File(app.cacheDir, "kitchen.touchrecipe")), RestoreMode.REPLACE)
        c.shopWeek(LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
        Log.i("KITCHEN151", "$came, ${c.shoppingList().live().size} groceries")
    }
}
