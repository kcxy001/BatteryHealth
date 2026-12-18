// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.data.battery

import com.abanana.abattery.domain.model.BatteryCapacityRules

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import com.abanana.abattery.domain.model.BatteryChargeStatus
import com.abanana.abattery.domain.model.BatteryHealthState
import com.abanana.abattery.domain.model.BatteryInfo
import com.abanana.abattery.domain.model.PowerPlugType
import com.abanana.abattery.data.db.BatteryDao
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics

@Singleton
class BatteryDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: BatteryDao,
) {
    init { RuntimeDiagnostics.configure(context) }
    private data class Metadata(val designMah: Int?, val fullMah: Int?, val hardwareCycles: Int?)

    // Current, voltage, temperature and charge state stay live. OEM metadata
    // changes slowly; cache failures as well as values and share across callers.
    private val dumpsysCache = RefreshCache<Pair<Map<String, String>, String>>(60_000L, SystemClock::elapsedRealtime)
    private val designCache = RefreshCache<Int?>(300_000L, SystemClock::elapsedRealtime)
    private val metadataCache = RefreshCache<Metadata>(60_000L, SystemClock::elapsedRealtime)

    private companion object {
        private const val PREFS_CYCLE_TRACK = "abattery_battery_cycle_track"
        // v1 used an incorrect mAh→µAh scale; retain old prefs, start correct tracking independently.
        private const val KEY_CC_LAST = "charge_counter_last_v2"
        private const val KEY_CC_ACC = "charge_counter_acc_uah_v2"
        private const val KEY_CC_EST = "charge_counter_est_cycles_v2"
        const val HEALTH_EXCELLENT = 9
        const val HEALTH_FAIR = 8

        val EXPLICIT_DESIGN_PATHS = listOf(
            "/sys/class/power_supply/battery/charge_full_design",
            "/sys/class/power_supply/Battery/charge_full_design",
            "/sys/class/power_supply/battery/charge_full_design_uah",
            "/sys/class/power_supply/Battery/charge_full_design_uah",
            "/sys/class/power_supply/bms/charge_full_design",
            "/sys/class/power_supply/bms/charge_full_design_uah",
            "/sys/class/power_supply/BMS/charge_full_design",
            "/sys/class/power_supply/google-battery/charge_full_design",
            "/sys/class/power_supply/maxfg/charge_full_design",
            "/sys/class/power_supply/maxfg/fg_fullcapnom",
            "/sys/class/power_supply/max170xx_battery/charge_full_design",
            "/sys/class/power_supply/max77705_battery/charge_full_design",
            "/sys/class/power_supply/qpnp-bms/charge_full_design",
        )
    }

    suspend fun getBatteryInfo(): BatteryInfo = withContext(Dispatchers.IO) {
        RuntimeDiagnostics.measureSuspending("battery.read") {
        val intent = BatteryReadings.stickyBatteryIntent(context)

        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (scale > 0) (level * 100 / scale) else 0

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val health = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        val healthState = mapHealthState(health)

        val tempRaw = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val temp = if (tempRaw !in -400..1000) Float.NaN else tempRaw / 10f

        val voltageRaw = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val voltage = voltageRaw / 1000f

        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "Unknown"

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val plugTypes = pluggedTypes(plugged)
        val chargeStatus = batteryChargeStatus(status)

        // Not all SDK stubs expose these constants; keys match AOSP BatteryManager.
        val maxCurUa = intent?.run {
            getIntExtra("max_charging_current", -1).takeIf { it > 0 }
        }
        val maxVoltUv = intent?.run {
            getIntExtra("max_charging_voltage", -1).takeIf { it > 0 }
        }

        val bm = context.getSystemService(BatteryManager::class.java)
        val currentMicroA = CurrentReading.sanitize(BatteryReadings.currentUa(bm), plugged, status, System.currentTimeMillis())

        val chargePowerW = if (voltage > 0f && currentMicroA != null) {
            val amps = currentMicroA / 1_000_000.0
            abs(amps * voltage).toFloat()
        } else {
            null
        }

        val levelFraction = if (scale > 0) level.toFloat() / scale else 1f
        val metadata = metadataCache.get {
            RuntimeDiagnostics.measure("battery.metadata") {
            val (dumpsys, dumpsysRaw) = readBatteryDumpsys()
            val design = designCache.get { RuntimeDiagnostics.measure("battery.design") { readDesignCapacityMah(dumpsys, dumpsysRaw) } }
            Metadata(design, readFullChargeCapacityMah(dumpsys, levelFraction, bm, design),
                readHardwareCycleCount(intent, dumpsys, dumpsysRaw)).also {
                if (it.designMah == null && it.fullMah == null && it.hardwareCycles == null)
                    RuntimeDiagnostics.unavailable("battery.metadata")
            }
            }
        }
        val hardwareCycles = readCycleCountFromBroadcast(intent) ?: metadata.hardwareCycles
        val profile = dao.activeProfile()
        val design = profile?.designCapacityMah?.takeIf { it in BatteryCapacityRules.MAH_RANGE } ?: metadata.designMah
        val cycleCount = hardwareCycles ?: estimateCyclesFromChargeCounter(bm,
            profile?.designCapacityMah ?: metadata.fullMah ?: design, profile?.id ?: "original")

        BatteryInfo(
            percent = pct,
            chargeStatus = chargeStatus,
            plugTypes = plugTypes,
            isCharging = charging,
            healthState = healthState,
            temperatureCelsius = temp,
            voltageV = voltage,
            currentMicroA = currentMicroA,
            chargePowerW = chargePowerW,
            maxChargingCurrentUa = maxCurUa,
            maxChargingVoltageUv = maxVoltUv,
            designCapacityMah = design,
            fullChargeCapacityMah = metadata.fullMah,
            cycleCount = cycleCount,
            cycleCountEstimated = hardwareCycles == null && cycleCount != null,
            technology = technology,
        )
        }
    }

    private fun batteryChargeStatus(status: Int): BatteryChargeStatus = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> BatteryChargeStatus.CHARGING
        BatteryManager.BATTERY_STATUS_DISCHARGING -> BatteryChargeStatus.DISCHARGING
        BatteryManager.BATTERY_STATUS_FULL -> BatteryChargeStatus.FULL
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> BatteryChargeStatus.NOT_CHARGING
        else -> BatteryChargeStatus.UNKNOWN
    }

    private fun pluggedTypes(plugged: Int): List<PowerPlugType> {
        if (plugged == 0) return emptyList()
        val parts = mutableListOf<PowerPlugType>()
        if (plugged and BatteryManager.BATTERY_PLUGGED_AC != 0) parts.add(PowerPlugType.AC)
        if (plugged and BatteryManager.BATTERY_PLUGGED_USB != 0) parts.add(PowerPlugType.USB)
        if (plugged and BatteryManager.BATTERY_PLUGGED_DOCK != 0) parts.add(PowerPlugType.DOCK)
        if (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0) parts.add(PowerPlugType.WIRELESS)
        return parts
    }

    fun designCapacityMahFallback(): Int? = designCache.get {
        RuntimeDiagnostics.measure("battery.design") {
        readFirstMah(EXPLICIT_DESIGN_PATHS)?.let { return@measure it }
        val (dumpsys, dumpsysRaw) = readBatteryDumpsys()
        readDesignCapacityMah(dumpsys, dumpsysRaw)
        }
    }

    private fun readDesignCapacityMah(
        dumpsys: Map<String, String>,
        dumpsysRaw: String,
    ): Int? {
        val explicitPaths = EXPLICIT_DESIGN_PATHS
        readFirstMah(explicitPaths)?.let { return it }

        scanPowerSupplyDirsForDesign()?.let { return it }

        for ((key, value) in dumpsys) {
            val k = key.lowercase()
            if (!k.contains("design")) continue
            if (k.contains("cycle") || k.contains("health")) continue
            if (k.contains("charge") || k.contains("full") || k.contains("cap") || k.contains("fcc")) {
                parseMahFromLooseString(value)?.let { return it }
            }
        }

        parseDesignMahFromDumpsysRaw(dumpsysRaw)?.let { return it }

        readDesignCapacityFromPowerProfile()?.let { return it }

        return null
    }

    private fun readDesignCapacityFromPowerProfile(): Int? {
        return try {
            val cls = Class.forName("com.android.internal.os.PowerProfile")
            val ctor = cls.getConstructor(Context::class.java)
            val inst = ctor.newInstance(context)
            val cap = cls.getMethod("getBatteryCapacity").invoke(inst) as? Double ?: return null
            val mah = cap.roundToInt()
            if (mah in BatteryCapacityRules.MAH_RANGE) mah else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: ReflectiveOperationException) {
            RuntimeDiagnostics.unavailable("battery.power_profile")
            null
        } catch (_: Exception) {
            RuntimeDiagnostics.unavailable("battery.power_profile")
            null
        }
    }

    private fun scanPowerSupplyDirsForDesign(): Int? {
        val base = File("/sys/class/power_supply")
        if (!base.isDirectory) return null
        val children = base.listFiles() ?: return null
        val tryNames = listOf(
            "charge_full_design",
            "charge_full_design_uah",
            "full_design_capacity",
            "nominal_full_capacity",
            "design_capacity",
        )
        for (dir in children) {
            if (!dir.isDirectory) continue
            for (name in tryNames) {
                val f = File(dir, name)
                if (f.exists() && f.canRead()) {
                    readFirstMah(listOf(f.absolutePath))?.let { return it }
                }
            }
        }
        return null
    }

    private fun parseMahFromLooseString(raw: String): Int? {
        val s = raw.trim()
        val num = Regex("(\\d{3,})").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        return when {
            num > 100_000L -> (num / BatteryCapacityRules.UAH_PER_MAH).toInt()
            num in BatteryCapacityRules.MAH_RANGE -> num.toInt()
            else -> null
        }
    }

    private fun parseDesignMahFromDumpsysRaw(raw: String): Int? {
        if (raw.isBlank()) return null
        val patterns = listOf(
            Regex("""(?i)charge\s*full\s*design[^0-9]*(\d{3,})"""),
            Regex("""(?i)full\s*design[^0-9]*(\d{3,})"""),
            Regex("""(?i)design\s*capacity[^0-9]*(\d{3,})"""),
            Regex("""(?i)nominal[^0-9]*(\d{3,})\s*mAh"""),
            Regex("""(?i)rated[^0-9]*(\d{3,})\s*mAh"""),
            Regex("""(?i)mChargeFullDesign[^0-9]*(\d{3,})"""),
        )
        for (re in patterns) {
            val m = re.find(raw) ?: continue
            val n = m.groupValues.getOrNull(1)?.toLongOrNull() ?: continue
            val mah = when {
                n > 100_000L -> (n / BatteryCapacityRules.UAH_PER_MAH).toInt()
                n in BatteryCapacityRules.MAH_RANGE -> n.toInt()
                else -> continue
            }
            return mah
        }
        return null
    }

    private fun readFullChargeCapacityMah(
        dumpsys: Map<String, String>,
        levelFraction: Float,
        bm: BatteryManager?,
        designFallback: Int?,
    ): Int? {
        val paths = listOf(
            "/sys/class/power_supply/battery/charge_full",
            "/sys/class/power_supply/Battery/charge_full",
            "/sys/class/power_supply/bms/charge_full",
        )
        readFirstMah(paths)?.let { return it }

        val chargeCounter = dumpsys.entries
            .firstOrNull { it.key.contains("charge counter", ignoreCase = true) }
            ?.value?.trim()?.toLongOrNull()
        if (chargeCounter != null && chargeCounter > 0 && levelFraction > 0f) {
            val fullUAh = chargeCounter / levelFraction
            val mah = (fullUAh / BatteryCapacityRules.UAH_PER_MAH.toFloat()).toInt()
            if (mah in BatteryCapacityRules.MAH_RANGE) return mah
        }
        try {
            if (bm != null) {
                val counter = BatteryReadings.chargeCounterUah(bm)
                if (counter > 0L && levelFraction > 0f) {
                    val fullUAh = counter / levelFraction
                    val mah = (fullUAh / BatteryCapacityRules.UAH_PER_MAH.toFloat()).toInt()
                    if (mah in BatteryCapacityRules.MAH_RANGE) return mah
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            RuntimeDiagnostics.unavailable("battery.full_charge")
        }
        return designFallback
    }

    private fun readFirstMah(paths: List<String>): Int? {
        for (path in paths) {
            try {
                val raw = File(path).readText().trim().toLongOrNull() ?: continue
                val mah = if (raw > 100_000L) (raw / BatteryCapacityRules.UAH_PER_MAH).toInt() else raw.toInt()
                if (mah in BatteryCapacityRules.MAH_RANGE) return mah
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                RuntimeDiagnostics.unavailable("battery.sysfs_capacity")
            }
        }
        return null
    }

    private fun readBatteryDumpsys(): Pair<Map<String, String>, String> = dumpsysCache.get {
        queryBatteryDumpsys()
    }

    private fun queryBatteryDumpsys(): Pair<Map<String, String>, String> = RuntimeDiagnostics.measure("battery.dumpsys") {
        try {
            val process = ProcessBuilder("dumpsys", "battery").redirectErrorStream(true).start()
            val output = try {
                if (process.waitFor(500, TimeUnit.MILLISECONDS)) {
                    BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
                } else {
                    RuntimeDiagnostics.unavailable("battery.dumpsys_timeout")
                    ""
                }
            } finally {
                process.destroyForcibly()
            }
            val map = output.lines()
                .mapNotNull { line ->
                    val parts = line.trim().split(":", limit = 2)
                    if (parts.size == 2) parts[0].trim() to parts[1].trim()
                    else null
                }
                .toMap()
            map to output
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            RuntimeDiagnostics.unavailable("battery.dumpsys")
            emptyMap<String, String>() to ""
        }
    }

    private fun parseLeadingInt(value: String): Int? =
        Regex("\\d+").find(value)?.value?.toIntOrNull()

    private fun readCycleCountFromBroadcast(intent: Intent?): Int? {
        val extras = intent?.extras ?: return null
        if (!extras.containsKey(BatteryManager.EXTRA_CYCLE_COUNT)) return null
        val v = extras.getInt(BatteryManager.EXTRA_CYCLE_COUNT, -1)
        return v.takeIf { it >= 0 }
    }

    private fun parseCycleFromDumpsysRaw(raw: String): Int? {
        if (raw.isBlank()) return null
        val patterns = listOf(
            Regex("""(?i)cycle\s*count[^:\n]{0,24}:\s*(\d+)"""),
            Regex("""(?i)mCycleCount\s*=\s*(\d+)"""),
            Regex("""(?i)charge\s*cycles?\s*:\s*(\d+)"""),
            Regex("""(?i)batt_cycle_count\s*:\s*(\d+)"""),
        )
        for (re in patterns) {
            val n = re.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (n != null && n > 0) return n
        }
        return null
    }

    private fun readCycleCountSysfs(): Int? {
        val sysfsPaths = listOf(
            "/sys/class/power_supply/battery/battery_cycle_count",
            "/sys/class/power_supply/battery/battery_cycle",
            "/sys/class/power_supply/battery/cycle_count",
            "/sys/class/power_supply/battery/cycle",
            "/sys/class/power_supply/Battery/cycle_count",
            "/sys/class/power_supply/bms/cycle_count",
            "/sys/class/power_supply/bms/charge_cycles",
            "/sys/class/power_supply/BMS/cycle_count",
            "/sys/class/power_supply/max170xx_battery/cycle_count",
            "/sys/class/power_supply/max170xx/cycle_count",
            "/sys/class/power_supply/maxfg/cycle_count",
            "/sys/class/power_supply/max77705_battery/cycle_count",
            "/sys/class/power_supply/qpnp-bms/cycle_count",
            "/sys/class/power_supply/google-battery/cycle_count",
            "/sys/class/power_supply/smb1351-battery/cycle_count",
            "/sys/class/power_supply/smb138x-battery/cycle_count",
            "/sys/class/power_supply/battery/charge_cycles",
        )
        for (path in sysfsPaths) {
            try {
                val file = File(path)
                if (file.exists() && file.canRead()) {
                    val text = file.readText().trim()
                    val v = text.toIntOrNull()
                    if (v != null && v > 0) return v
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                RuntimeDiagnostics.unavailable("battery.sysfs_cycles")
            }
        }
        return null
    }

    @Synchronized
    private fun estimateCyclesFromChargeCounter(
        bm: BatteryManager?,
        capacityMah: Int?,
        profileId: String,
    ): Int? {
        if (bm == null || capacityMah == null || capacityMah !in BatteryCapacityRules.MAH_RANGE) return null
        val counter = BatteryReadings.chargeCounterUah(bm)
        if (counter <= 0L) return null

        val prefs = context.getSharedPreferences(PREFS_CYCLE_TRACK, Context.MODE_PRIVATE)
        val suffix = if (profileId == "original") "" else "_$profileId"
        val previous = ChargeCycleCounter.State(
            prefs.getLong(KEY_CC_LAST + suffix, -1L), prefs.getLong(KEY_CC_ACC + suffix, 0L), prefs.getInt(KEY_CC_EST + suffix, 0),
        )
        val state = ChargeCycleCounter.update(previous, counter, capacityMah)
        if (state != previous) prefs.edit()
            .putLong(KEY_CC_LAST + suffix, state.lastCounterUah)
            .putLong(KEY_CC_ACC + suffix, state.accumulatedUah)
            .putInt(KEY_CC_EST + suffix, state.cycles)
            .apply()
        return state.cycles.takeIf { it > 0 }
    }

    private fun readHardwareCycleCount(
        intent: Intent?,
        dumpsys: Map<String, String>,
        dumpsysRaw: String,
    ): Int? {
        readCycleCountFromBroadcast(intent)?.let { return it }

        val fromDumpsysMap = dumpsys.entries
            .firstOrNull { it.key.contains("cycle", ignoreCase = true) }
            ?.value
            ?.let { parseLeadingInt(it) }
            ?.takeIf { it > 0 }
        if (fromDumpsysMap != null) return fromDumpsysMap

        parseCycleFromDumpsysRaw(dumpsysRaw)?.let { return it }
        return readCycleCountSysfs()
    }

    private fun mapHealthState(health: Int): BatteryHealthState {
        if (health == -1) return BatteryHealthState.UNKNOWN
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && health == HEALTH_EXCELLENT) {
            return BatteryHealthState.EXCELLENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && health == HEALTH_FAIR) {
            return BatteryHealthState.FAIR
        }
        return when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> BatteryHealthState.GOOD
            BatteryManager.BATTERY_HEALTH_OVERHEAT,
            BatteryManager.BATTERY_HEALTH_DEAD,
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE,
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE,
            BatteryManager.BATTERY_HEALTH_COLD,
            -> BatteryHealthState.POOR
            else -> BatteryHealthState.UNKNOWN
        }
    }

}
