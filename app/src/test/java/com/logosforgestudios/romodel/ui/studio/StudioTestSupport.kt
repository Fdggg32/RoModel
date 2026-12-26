package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows.shadowOf
import java.time.Duration

fun newViewModel() = StudioViewModel(ApplicationProvider.getApplicationContext<Application>())

/** Runs main-thread work until [condition] holds (background IO needs real time). */
fun await(what: String, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 10_000
    while (System.currentTimeMillis() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        if (condition()) return
        Thread.sleep(5)
    }
    throw AssertionError("timed out waiting for $what")
}

fun advance(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
