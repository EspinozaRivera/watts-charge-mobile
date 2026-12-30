package com.wattscharge.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.wattscharge.app.R
import com.wattscharge.app.data.ChargingPreferences
import com.wattscharge.app.databinding.ActivityMainBinding
import com.wattscharge.app.power.BatteryReader
import com.wattscharge.app.power.ChargeSource
import com.wattscharge.app.power.CurrentUnitMode
import com.wattscharge.app.service.ChargingMonitorController
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: ChargingPreferences
    private lateinit var batteryReader: BatteryReader
    private val iconGenerator = WattsIconGenerator()

    private val uiHandler = Handler(Looper.getMainLooper())
    private var suppressSwitchListener = false

    private val uiRefreshRunnable = object : Runnable {
        override fun run() {
            refreshTelemetry()
            uiHandler.postDelayed(this, UI_REFRESH_MS)
        }
    }

    private val requestNotificationsPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                enableMonitoring()
            } else {
                setSwitchCheckedSilently(false)
                Toast.makeText(
                    this,
                    R.string.permission_notifications_required,
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = ChargingPreferences(this)
        batteryReader = BatteryReader(this)

        setupControls()
    }

    override fun onResume() {
        super.onResume()
        ChargingMonitorController.ensureArmedIfEnabled(this)
        syncControlsFromPrefs()
        refreshBatteryOptimizationButton()
        refreshTelemetry()
        uiHandler.removeCallbacks(uiRefreshRunnable)
        uiHandler.postDelayed(uiRefreshRunnable, UI_REFRESH_MS)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(uiRefreshRunnable)
        super.onPause()
    }

    private fun setupControls() {
        binding.switchEnableIndicator.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchListener) return@setOnCheckedChangeListener

            if (isChecked) {
                if (hasNotificationPermission()) {
                    enableMonitoring()
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requestNotificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else {
                ChargingMonitorController.setMonitoringEnabled(this, false)
            }
        }

        binding.chipGroupIconLayout.setOnCheckedStateChangeListener { _, checkedIds ->
            val selected = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            prefs.iconLayout = when (selected) {
                R.id.chipLayoutTop -> IconLayout.UNIT_TOP
                R.id.chipLayoutRight -> IconLayout.UNIT_RIGHT
                R.id.chipLayoutLeft -> IconLayout.UNIT_LEFT
                else -> IconLayout.UNIT_BOTTOM
            }
            refreshTelemetry()
            ChargingMonitorController.refreshNotificationIfCharging(this)
        }

        binding.chipGroupInterval.setOnCheckedStateChangeListener { _, checkedIds ->
            val selected = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            prefs.updateIntervalMs = when (selected) {
                R.id.chipIntervalFast -> ChargingPreferences.INTERVAL_FAST_MS
                R.id.chipIntervalUltra -> ChargingPreferences.INTERVAL_ECO_MS
                else -> ChargingPreferences.DEFAULT_INTERVAL_MS
            }
        }

        binding.chipGroupUnit.setOnCheckedStateChangeListener { _, checkedIds ->
            val selected = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            prefs.currentUnitMode = when (selected) {
                R.id.chipUnitUa -> CurrentUnitMode.MICRO_AMPS
                R.id.chipUnitMa -> CurrentUnitMode.MILLI_AMPS
                else -> CurrentUnitMode.AUTO
            }
            batteryReader.resetSession()
            refreshTelemetry()
        }

        binding.btnBatteryOptimization.setOnClickListener {
            requestIgnoreBatteryOptimizations()
        }
    }

    private fun syncControlsFromPrefs() {
        setSwitchCheckedSilently(prefs.isMonitoringEnabled)

        val layoutChipId = when (prefs.iconLayout) {
            IconLayout.UNIT_TOP -> R.id.chipLayoutTop
            IconLayout.UNIT_RIGHT -> R.id.chipLayoutRight
            IconLayout.UNIT_LEFT -> R.id.chipLayoutLeft
            IconLayout.UNIT_BOTTOM -> R.id.chipLayoutBottom
        }
        binding.chipGroupIconLayout.check(layoutChipId)

        val intervalChipId = when (prefs.updateIntervalMs) {
            ChargingPreferences.INTERVAL_FAST_MS -> R.id.chipIntervalFast
            ChargingPreferences.INTERVAL_ECO_MS -> R.id.chipIntervalUltra
            else -> R.id.chipIntervalBalanced
        }
        binding.chipGroupInterval.check(intervalChipId)

        val unitChipId = when (prefs.currentUnitMode) {
            CurrentUnitMode.MICRO_AMPS -> R.id.chipUnitUa
            CurrentUnitMode.MILLI_AMPS -> R.id.chipUnitMa
            CurrentUnitMode.AUTO -> R.id.chipUnitAuto
        }
        binding.chipGroupUnit.check(unitChipId)
    }

    private fun enableMonitoring() {
        setSwitchCheckedSilently(true)
        ChargingMonitorController.setMonitoringEnabled(this, true)
    }

    private fun setSwitchCheckedSilently(checked: Boolean) {
        suppressSwitchListener = true
        binding.switchEnableIndicator.isChecked = checked
        suppressSwitchListener = false
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun refreshTelemetry() {
        val snapshot = batteryReader.readSnapshot(prefs.currentUnitMode)

        if (snapshot.isCharging) {
            if (snapshot.watts > prefs.sessionPeakWatts) {
                prefs.sessionPeakWatts = snapshot.watts
            }
            val sourceLabel = when (snapshot.chargeSource) {
                ChargeSource.AC -> getString(R.string.source_ac)
                ChargeSource.USB -> getString(R.string.source_usb)
                ChargeSource.WIRELESS -> getString(R.string.source_wireless)
                ChargeSource.NONE -> ""
            }
            binding.tvChargingStatus.text = getString(R.string.status_charging_format, sourceLabel)
            binding.tvChargingStatus.setTextColor(getColor(R.color.accent_charging))
            binding.tvLiveWatts.text = String.format(Locale.getDefault(), "%.1f W", snapshot.watts)
        } else {
            binding.tvChargingStatus.text = getString(R.string.status_not_charging)
            binding.tvChargingStatus.setTextColor(getColor(R.color.accent_idle))
            binding.tvLiveWatts.text = getString(R.string.status_waiting_watts)
        }

        binding.ivIconPreview.setImageBitmap(
            iconGenerator.renderBitmap(snapshot.displayWatts, prefs.iconLayout)
        )
        binding.tvVoltage.text = String.format(Locale.getDefault(), "%.2f V", snapshot.voltageVolts)
        binding.tvCurrent.text = String.format(Locale.getDefault(), "%d mA", snapshot.currentMa.roundToInt())
        binding.tvTemperature.text = String.format(Locale.getDefault(), "%.1f °C", snapshot.temperatureC)
        binding.tvBatteryPercent.text = String.format(Locale.getDefault(), "%d %%", snapshot.batteryPercent)

        val peak = prefs.sessionPeakWatts
        binding.tvPeakWatts.text = if (peak >= 0.5) {
            String.format(Locale.getDefault(), "%.1f W", peak)
        } else {
            "-- W"
        }
    }

    private fun refreshBatteryOptimizationButton() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val ignoring = pm.isIgnoringBatteryOptimizations(packageName)
        binding.btnBatteryOptimization.isEnabled = !ignoring
        binding.btnBatteryOptimization.setText(
            if (ignoring) R.string.battery_opt_button_done else R.string.battery_opt_button_request
        )
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    companion object {
        private const val UI_REFRESH_MS = 2_000L
    }
}
