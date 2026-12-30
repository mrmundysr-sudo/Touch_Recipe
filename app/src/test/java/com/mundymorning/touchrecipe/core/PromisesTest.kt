package com.mundymorning.touchrecipe.core

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** What the store listing and the Settings page promise about privacy, checked in the app as it is installed. */
@RunWith(AndroidJUnit4::class)
class PromisesTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val info get() = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS or PackageManager.GET_ACTIVITIES)

    @Test fun nothingInTheAppCanReportHowItIsUsed() {
        val parts = info.services.orEmpty().map { it.name } + info.receivers.orEmpty().map { it.name } + info.providers.orEmpty().map { it.name }
        assertTrue("the text reader is still there: $parts", parts.any { "mlkit" in it })
        assertEquals(emptyList<String>(), parts.filter { p -> listOf("datatransport", "firebase", "measurement", "analytics", "crashlytics", "gms.ads").any { it in p.lowercase() } })
    }

    @Test fun onlyTheExpectedPermissionsAreAsked() {
        val asked = info.requestedPermissions.orEmpty().map { it.substringAfterLast('.') }.filter { it != "DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" }.sorted()
        for (never in listOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "READ_CONTACTS", "AD_ID", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "GET_ACCOUNTS", "READ_PHONE_STATE", "QUERY_ALL_PACKAGES", "USE_EXACT_ALARM")) assertFalse(never, never in asked)
        println("PERMISSIONS $asked")
    }
}
