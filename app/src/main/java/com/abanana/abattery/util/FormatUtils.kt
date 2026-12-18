// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.util

/** Estimated cycles measure in-app throughput, independent of the OEM counter. */
fun formatBatteryCycleCount(
    count: Int?,
    estimated: Boolean,
    na: String,
    estimatedPattern: String,
): String = when {
    count == null -> na
    estimated -> estimatedPattern.format(count)
    else -> count.toString()
}
