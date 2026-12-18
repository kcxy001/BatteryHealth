package com.abanana.abattery.data.battery

import com.abanana.abattery.domain.model.BatteryCapacityRules

/** Equivalent full charges recorded since tracking began, used only without a hardware cycle count. */
internal object ChargeCycleCounter {
    data class State(val lastCounterUah: Long = -1, val accumulatedUah: Long = 0, val cycles: Int = 0)

    fun update(state: State, counterUah: Long, capacityMah: Int): State {
        if (counterUah <= 0 || capacityMah !in BatteryCapacityRules.MAH_RANGE) return state
        val capacityUah = capacityMah * BatteryCapacityRules.UAH_PER_MAH
        val delta = counterUah - state.lastCounterUah
        val total = state.accumulatedUah + if (state.lastCounterUah > 0 && delta in 1 until capacityUah * 3) delta else 0L
        return State(counterUah, total % capacityUah, state.cycles + (total / capacityUah).toInt())
    }
}
