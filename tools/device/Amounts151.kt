package com.mundymorning.touchrecipe

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.quantity.Quantities
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What version 1.5.1 makes of amounts for 8 people instead of 6, on a phone. Android's text patterns read \G differently than the Java they
 * were tested with, so only the first number was changed. Runs with 1.5.1 only (its copy lives in that checkout's androidTest folder).
 */
@RunWith(AndroidJUnit4::class)
class Amounts151 {
    @Test fun forEightInsteadOfSix() {
        listOf("3-4 lb chuck roast", "1 1/2 cups flour", "1/2 cup sugar", "2.5 cups milk", "1½ cups cream", "3 eggs").forEach { Log.i("AMOUNTS", "1.5.1: $it -> ${Quantities.scale(it, 8.0 / 6)}") }
    }
}
