package com.mundymorning.touchrecipe.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/*
 * Everything that keeps, saves, sends and brings back a family's recipes, once more on the oldest Android versions the app
 * runs on. Android 8 and 9 lack things newer ones have: until December 2026 every backup failed there, because a database
 * helper can only be closed with "use" since Android 10, and no test on a newer version could show it.
 */
@RunWith(AndroidJUnit4::class) @Config(sdk = [26, 28]) class SafekeepingOnOldPhonesTest : SafekeepingTest()
@RunWith(AndroidJUnit4::class) @Config(sdk = [26, 28]) class SharingOnOldPhonesTest : ShareTest()
@RunWith(AndroidJUnit4::class) @Config(sdk = [26, 28]) class DataOnOldPhonesTest : DataTest()
@RunWith(AndroidJUnit4::class) @Config(sdk = [26, 28]) class PlansOnOldPhonesTest : PlannerDataTest()
