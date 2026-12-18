package com.abanana.abattery.service

import com.abanana.abattery.data.monitor.MonitorSettings
import org.junit.Assert.*
import org.junit.Test

class BatteryAlertStateMachineTest {
    private val enabled = MonitorSettings(chargeAlertEnabled = true, temperatureAlertEnabled = true)
    @Test fun chargingNotifiesOnceAcrossReconstructionAndRearmsOnUnplug() {
        val first = BatteryAlertStateMachine.evaluate(BatteryAlertStateMachine.State(), enabled, true, 80, 30f)
        assertEquals(listOf(BatteryAlertStateMachine.Kind.CHARGE), first.alerts)
        val reconstructed = first.state.copy()
        assertTrue(BatteryAlertStateMachine.evaluate(reconstructed, enabled, true, 90, 30f).alerts.isEmpty())
        val off = BatteryAlertStateMachine.evaluate(reconstructed, enabled, false, 90, 30f)
        assertEquals(listOf(BatteryAlertStateMachine.Kind.CHARGE),
            BatteryAlertStateMachine.evaluate(off.state, enabled, true, 90, 30f).alerts)
    }
    @Test fun thresholdsChangeRearmsAndIntervalChangeDoesNot() {
        val first = BatteryAlertStateMachine.evaluate(BatteryAlertStateMachine.State(), enabled, true, 90, 30f)
        assertTrue(BatteryAlertStateMachine.evaluate(first.state, enabled.copy(chargeIntervalSec = 5), true, 90, 30f).alerts.isEmpty())
        assertEquals(listOf(BatteryAlertStateMachine.Kind.CHARGE),
            BatteryAlertStateMachine.evaluate(first.state, enabled.copy(chargeAlertPercent = 85), true, 90, 30f).alerts)
    }
    @Test fun aNewPersistedSessionRearmsWithoutResettingOnServiceRecreation() {
        val first = BatteryAlertStateMachine.evaluate(BatteryAlertStateMachine.State(), enabled, true, 95, 30f, 1000L)
        assertTrue(BatteryAlertStateMachine.evaluate(first.state.copy(), enabled, true, 95, 30f, 1000L).alerts.isEmpty())
        assertEquals(listOf(BatteryAlertStateMachine.Kind.CHARGE),
            BatteryAlertStateMachine.evaluate(first.state, enabled, true, 95, 30f, 2000L).alerts)
    }
    @Test fun temperatureHysteresisAndIndependentLatches() {
        val first = BatteryAlertStateMachine.evaluate(BatteryAlertStateMachine.State(), enabled, false, 50, 46f)
        assertEquals(listOf(BatteryAlertStateMachine.Kind.HIGH_TEMPERATURE), first.alerts)
        val edge = BatteryAlertStateMachine.evaluate(first.state, enabled, false, 50, 44.5f)
        assertTrue(BatteryAlertStateMachine.evaluate(edge.state, enabled, false, 50, 46f).alerts.isEmpty())
        val normal = BatteryAlertStateMachine.evaluate(edge.state, enabled, false, 50, 44f)
        assertEquals(listOf(BatteryAlertStateMachine.Kind.HIGH_TEMPERATURE),
            BatteryAlertStateMachine.evaluate(normal.state, enabled, false, 50, 46f).alerts)
        val low = BatteryAlertStateMachine.evaluate(first.state, enabled, false, 50, 4f)
        assertEquals(listOf(BatteryAlertStateMachine.Kind.LOW_TEMPERATURE), low.alerts)
        assertFalse(low.state.highLatched)
    }
    @Test fun unknownValuesAndDisabledDefaultsNeverNotify() {
        assertTrue(BatteryAlertStateMachine.evaluate(BatteryAlertStateMachine.State(), enabled, true, null, Float.NaN).alerts.isEmpty())
        assertTrue(BatteryAlertStateMachine.evaluate(BatteryAlertStateMachine.State(), MonitorSettings.DEFAULT, true, 100, 60f).alerts.isEmpty())
        assertTrue(BatteryAlertStateMachine.evaluate(BatteryAlertStateMachine.State(), enabled, true, 150, 120f).alerts.isEmpty())
    }
}
