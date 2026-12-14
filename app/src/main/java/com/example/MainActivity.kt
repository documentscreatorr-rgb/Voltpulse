package com.example

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences

    private val overlayPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshStatusBadges()
            SystemMonitorService.startOrSync(this)
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshStatusBadges()
            SystemMonitorService.startOrSync(this)
        }

    private val launcherRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshStatusBadges()
        }

    private val accessibilitySettingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshStatusBadges()
            SystemMonitorService.startOrSync(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPreferences(this)

        applySystemBarInsets()
        bindInitialState()
        bindInteractions()
        observeServiceState()

        refreshStatusBadges()
        SystemMonitorService.startOrSync(this)
    }

    override fun onResume() {
        super.onResume()
        refreshStatusBadges()
    }

    private fun applySystemBarInsets() {
        val baseLeft = binding.rootContainer.paddingLeft
        val baseTop = binding.rootContainer.paddingTop
        val baseRight = binding.rootContainer.paddingRight
        val baseBottom = binding.rootContainer.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = baseLeft + bars.left,
                top = baseTop + bars.top,
                right = baseRight + bars.right,
                bottom = baseBottom + bars.bottom
            )
            insets
        }
    }

    private fun bindInitialState() {
        binding.switchChargingOverlay.isChecked = prefs.chargingOverlayEnabled
        val styleChipId = when (prefs.chargingAnimationStyle) {
            AppPreferences.STYLE_HYPERWAVE_LIQUID -> R.id.chipStyleHyperWave
            AppPreferences.STYLE_WARP_REACTOR -> R.id.chipStyleWarp
            AppPreferences.STYLE_SOLAR_PULSE -> R.id.chipStyleSolar
            AppPreferences.STYLE_DARK_CIRCLE -> R.id.chipStyleDarkCircle
            else -> R.id.chipStyleSuperVooc
        }
        binding.chipGroupStyle.check(styleChipId)

        binding.switchNetworkSpeed.isChecked = prefs.networkSpeedEnabled
        updateNetworkControlsEnabled(prefs.networkSpeedEnabled)
        refreshOffsetReadouts()
    }

    private fun bindInteractions() {
        binding.btnEnableAccessibility.setOnClickListener {
            openAccessibilitySettings()
        }

        binding.btnOpenAppInfo.setOnClickListener {
            openAppInfoSettings()
        }

        binding.btnSetLauncher.setOnClickListener {
            requestDefaultLauncherRole()
        }

        binding.btnGrantOverlay.setOnClickListener {
            requestOverlayPermission()
        }

        binding.btnGrantNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        binding.switchChargingOverlay.setOnCheckedChangeListener { _, isChecked ->
            prefs.chargingOverlayEnabled = isChecked
            if (isChecked && !hasAnyOverlayCapability()) {
                Toast.makeText(this, R.string.toast_grant_overlay_first, Toast.LENGTH_SHORT).show()
            }
            SystemMonitorService.startOrSync(this)
        }

        binding.chipGroupStyle.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            prefs.chargingAnimationStyle = when (checkedId) {
                R.id.chipStyleHyperWave -> AppPreferences.STYLE_HYPERWAVE_LIQUID
                R.id.chipStyleWarp -> AppPreferences.STYLE_WARP_REACTOR
                R.id.chipStyleSolar -> AppPreferences.STYLE_SOLAR_PULSE
                R.id.chipStyleDarkCircle -> AppPreferences.STYLE_DARK_CIRCLE
                else -> AppPreferences.STYLE_SUPERVOOC_TURBINE
            }
        }

        binding.btnTestCharging.setOnClickListener {
            if (!hasAnyOverlayCapability()) {
                Toast.makeText(this, R.string.toast_grant_overlay_first, Toast.LENGTH_SHORT).show()
                openAccessibilitySettings()
                return@setOnClickListener
            }
            SystemMonitorService.triggerTestOverlay(this)
        }

        binding.switchNetworkSpeed.setOnCheckedChangeListener { _, isChecked ->
            applyNetworkSpeedToggle(isChecked)
        }

        binding.btnToggleDataSpeed.setOnClickListener {
            val nextState = !prefs.networkSpeedEnabled
            binding.switchNetworkSpeed.isChecked = nextState
        }

        binding.sliderOffsetX.addOnChangeListener { _, value, fromUser ->
            val dp = value.toInt()
            binding.tvOffsetXValue.text = formatOffsetLabel(dp)
            if (fromUser) {
                prefs.manualAdjustXDp = dp
                VoltPulseAccessibilityService.updatePositionNow()
            }
        }

        binding.sliderOffsetY.addOnChangeListener { _, value, fromUser ->
            val dp = value.toInt()
            binding.tvOffsetYValue.text = formatOffsetLabel(dp)
            if (fromUser) {
                prefs.manualAdjustYDp = dp
                VoltPulseAccessibilityService.updatePositionNow()
            }
        }

        binding.btnResetPosition.setOnClickListener {
            prefs.resetPosition()
            refreshOffsetReadouts()
            VoltPulseAccessibilityService.updatePositionNow()
        }
    }

    private fun refreshOffsetReadouts() {
        binding.sliderOffsetX.value = prefs.manualAdjustXDp.toFloat()
        binding.sliderOffsetY.value = prefs.manualAdjustYDp.toFloat()
        binding.tvOffsetXValue.text = formatOffsetLabel(prefs.manualAdjustXDp)
        binding.tvOffsetYValue.text = formatOffsetLabel(prefs.manualAdjustYDp)
    }

    private fun formatOffsetLabel(dp: Int): String {
        return if (dp == 0) {
            getString(R.string.offset_dp_auto)
        } else {
            getString(R.string.offset_dp_signed, dp)
        }
    }

    private fun hasAnyOverlayCapability(): Boolean {
        return VoltPulseAccessibilityService.isConnected ||
            VoltPulseAccessibilityService.isEnabledInSettings(this) ||
            Settings.canDrawOverlays(this)
    }

    private fun applyNetworkSpeedToggle(isChecked: Boolean) {
        prefs.networkSpeedEnabled = isChecked
        updateNetworkControlsEnabled(isChecked)
        if (isChecked && !hasAnyOverlayCapability()) {
            Toast.makeText(this, R.string.toast_grant_overlay_first, Toast.LENGTH_SHORT).show()
        }
        SystemMonitorService.startOrSync(this)
    }

    private fun updateNetworkControlsEnabled(enabled: Boolean) {
        binding.btnToggleDataSpeed.text = getString(
            if (enabled) R.string.btn_data_speed_on else R.string.btn_data_speed_off
        )
        binding.sliderOffsetX.isEnabled = enabled
        binding.sliderOffsetY.isEnabled = enabled
        binding.btnResetPosition.isEnabled = enabled
    }

    private fun observeServiceState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    SystemMonitorService.isServiceRunning.collect {
                        updateServiceBanner()
                    }
                }
                launch {
                    SystemMonitorService.isZeroNotificationMode.collect {
                        updateServiceBanner()
                    }
                }
                launch {
                    SystemMonitorService.currentSpeedText.collect { speed ->
                        binding.tvLiveSpeedPreview.text = speed
                    }
                }
            }
        }
    }

    private fun updateServiceBanner() {
        val running = SystemMonitorService.isServiceRunning.value
        val zeroNotif = SystemMonitorService.isZeroNotificationMode.value ||
            VoltPulseAccessibilityService.isConnected

        when {
            running && zeroNotif -> {
                binding.tvServiceStatus.text = getString(R.string.service_status_active)
                binding.tvServiceStatus.setTextColor(
                    ContextCompat.getColor(this, R.color.emerald_primary)
                )
                binding.tvServiceDesc.text = getString(R.string.service_desc_active)
            }
            running -> {
                binding.tvServiceStatus.text = getString(R.string.service_status_fallback)
                binding.tvServiceStatus.setTextColor(
                    ContextCompat.getColor(this, R.color.cyan_accent)
                )
                binding.tvServiceDesc.text = getString(R.string.service_desc_fallback)
            }
            else -> {
                binding.tvServiceStatus.text = getString(R.string.service_status_paused)
                binding.tvServiceStatus.setTextColor(
                    ContextCompat.getColor(this, R.color.amber_warn)
                )
                binding.tvServiceDesc.text = getString(R.string.service_desc_paused)
            }
        }
    }

    private fun refreshStatusBadges() {
        val isAccessibilityActive = VoltPulseAccessibilityService.isConnected ||
            VoltPulseAccessibilityService.isEnabledInSettings(this)
        binding.btnEnableAccessibility.apply {
            text = getString(if (isAccessibilityActive) R.string.status_active else R.string.action_enable)
            isEnabled = !isAccessibilityActive
        }
        binding.btnOpenAppInfo.visibility =
            if (isAccessibilityActive) android.view.View.GONE else android.view.View.VISIBLE

        val isDefaultLauncher = isVoltPulseDefaultLauncher()
        binding.btnSetLauncher.apply {
            isEnabled = !isDefaultLauncher
            text = getString(
                if (isDefaultLauncher) R.string.launcher_status_active
                else R.string.launcher_status_set
            )
        }

        val hasOverlay = Settings.canDrawOverlays(this)
        binding.btnGrantOverlay.apply {
            isEnabled = !hasOverlay
            text = getString(if (hasOverlay) R.string.status_granted else R.string.action_grant)
        }

        val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        binding.btnGrantNotifications.apply {
            isEnabled = !hasNotifications
            text = getString(if (hasNotifications) R.string.status_granted else R.string.action_grant)
        }
        updateServiceBanner()
    }

    private fun isVoltPulseDefaultLauncher(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                return roleManager.isRoleHeld(RoleManager.ROLE_HOME)
            }
        }
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.resolveActivity(
                homeIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return resolved?.activityInfo?.packageName == packageName
    }

    private fun requestDefaultLauncherRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null &&
                roleManager.isRoleAvailable(RoleManager.ROLE_HOME) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_HOME)
            ) {
                launcherRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
        }
        try {
            launcherRoleLauncher.launch(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (_: Exception) {
            try {
                val chooser = Intent.createChooser(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    getString(R.string.launcher_role_title)
                )
                launcherRoleLauncher.launch(chooser)
            } catch (_: Exception) {
                launcherRoleLauncher.launch(Intent(Settings.ACTION_SETTINGS))
            }
        }
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermissionLauncher.launch(intent)
    }

    private fun openAccessibilitySettings() {
        try {
            accessibilitySettingsLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            accessibilitySettingsLauncher.launch(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun openAppInfoSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        accessibilitySettingsLauncher.launch(intent)
    }
}
