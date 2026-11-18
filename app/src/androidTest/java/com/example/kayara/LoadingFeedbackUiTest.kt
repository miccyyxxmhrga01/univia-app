package com.example.kayara

import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoadingFeedbackUiTest {
    @Test fun fastCacheReadCancelsSpinnerButColdFetchShowsNativeProgress() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var progress: UniviaLoadingIndicator
            scenario.onActivity { activity ->
                progress = UniviaLoadingIndicator(activity)
                activity.addContentView(progress, FrameLayout.LayoutParams(64, 64))
                progress.loading(true)
                progress.loading(false)
            }
            android.os.SystemClock.sleep(300)
            scenario.onActivity { assertEquals(View.GONE, progress.visibility); progress.loading(true) }
            android.os.SystemClock.sleep(300)
            scenario.onActivity { assertEquals(View.VISIBLE, progress.visibility); progress.loading(false) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertFalse(progress.isShown) }
        }
    }
}
