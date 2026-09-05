package com.lazarus.training.ui

import java.util.Locale

// Derive from the persisted start, rather than counting UI ticks or running a service.
fun sessionTime(start: Long, end: Long): String {
    val seconds = (end - start).coerceAtLeast(0) / 1000
    return if (seconds < 3600) String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}
