@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.runplan.core

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.CLOCK_MONOTONIC_RAW
import platform.posix.clock_gettime
import platform.posix.timespec

/** Milliseconds since the device started, counting on while it sleeps and never jumping when the time is set. */
fun steadyClockMs(): Long = memScoped {
    val t = alloc<timespec>()
    clock_gettime(CLOCK_MONOTONIC_RAW.convert(), t.ptr)
    t.tv_sec * 1000L + t.tv_nsec / 1_000_000L
}
