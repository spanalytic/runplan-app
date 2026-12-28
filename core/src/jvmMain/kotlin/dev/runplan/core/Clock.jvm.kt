package dev.runplan.core

import java.util.TimeZone

actual fun wallClockMs(): Long = System.currentTimeMillis()

actual fun localOffsetMs(wallMs: Long): Long = TimeZone.getDefault().getOffset(wallMs).toLong()
