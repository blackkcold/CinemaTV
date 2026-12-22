package dev.cinematv.ui.shared

import android.app.ActivityManager
import android.content.Context
import android.os.Build

fun deviceProfile(context: Context): DeviceProfile {
    val api = Build.VERSION.SDK_INT
    // The policy already selects BASIC below 31. Some TV firmware has a missing
    // or throwing ActivityManager; never let a capacity hint prevent startup.
    if (api < 31) return resolveDeviceProfile(true, 0, api)
    val capacity = readPlatformHint<Pair<Boolean, Int>?>(null) {
        val manager = context.getSystemService(ActivityManager::class.java)
        if (manager == null) null else manager.isLowRamDevice to manager.memoryClass
    } ?: return resolveDeviceProfile(true, 0, api)
    return resolveDeviceProfile(capacity.first, capacity.second, api)
}

/** A broken vendor service is optional; VM errors must still propagate. */
internal inline fun <T> readPlatformHint(fallback: T, read: () -> T): T =
    try { read() } catch (_: RuntimeException) { fallback }
