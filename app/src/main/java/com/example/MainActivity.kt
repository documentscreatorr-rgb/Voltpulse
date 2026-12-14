package com.example

import android.Manifest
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
            refreshPermissionBadges()
            SystemMonitorService.startOrSync(this)
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionBadges()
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

        refreshPermissionBadges()
        SystemMonitorService.startOrSync(this)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionBadges()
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

        binding.switchNetworkSpeed.isChecked = prefs.networkSpeedEnabled
        binding.switchStatusBarPill.isChecked = prefs.statusBarOverlayEnabled
        binding.switchDynamicIcon.isChecked = prefs.notificationIconEnabled
        updateNetworkControlsEnabled(prefs.networkSpeedEnabled)

        binding.sliderOffsetX.value = prefs.statusBarOffsetX.toFloat()
        binding.sliderOffsetY.value = prefs.statusBarOffsetY.toFloat()
        binding.tvOffsetXValue.text = getString(R.string.offset_dp_value, prefs.statusBarOffsetX)
        binding.tvOffsetYValue.text = getString(R.string.offset_dp_value, prefs.statusBarOffsetY)
    }

    private fun bindInteractions() {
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
            if (isChecked && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.toast_grant_overlay_first, Toast.LENGTH_SHORT).show()
            }
            SystemMonitorService.startOrSync(this)
        }

        binding.btnTestCharging.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.toast_grant_overlay_first, Toast.LENGTH_SHORT).show()
                requestOverlayPermission()
                return@setOnClickListener
            }
            SystemMonitorService.triggerTestOverlay(this)
        }

        binding.switchNetworkSpeed.setOnCheckedChangeListener { _, isChecked ->
            prefs.networkSpeedEnabled = isChecked
            updateNetworkControlsEnabled(isChecked)
            SystemMonitorService.startOrSync(this)
        }

        binding.switchStatusBarPill.setOnCheckedChangeListener { _, isChecked ->
            prefs.statusBarOverlayEnabled = isChecked
            if (isChecked && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.toast_grant_overlay_first, Toast.LENGTH_SHORT).show()
            }
            SystemMonitorService.startOrSync(this)
        }

        binding.switchDynamicIcon.setOnCheckedChangeListener { _, isChecked ->
            prefs.notificationIconEnabled = isChecked
            SystemMonitorService.startOrSync(this)
        }

        binding.sliderOffsetX.addOnChangeListener { _, value, fromUser ->
            val dp = value.toInt()
            binding.tvOffsetXValue.text = getString(R.string.offset_dp_value, dp)
            if (fromUser) {
                prefs.statusBarOffsetX = dp
            }
        }

        binding.sliderOffsetY.addOnChangeListener { _, value, fromUser ->
            val dp = value.toInt()
            binding.tvOffsetYValue.text = getString(R.string.offset_dp_value, dp)
            if (fromUser) {
                prefs.statusBarOffsetY = dp
            }
        }

        binding.btnResetPosition.setOnClickListener {
            prefs.resetPosition()
            binding.sliderOffsetX.value = prefs.statusBarOffsetX.toFloat()
            binding.sliderOffsetY.value = prefs.statusBarOffsetY.toFloat()
            binding.tvOffsetXValue.text =
                getString(R.string.offset_dp_value, prefs.statusBarOffsetX)
            binding.tvOffsetYValue.text =
                getString(R.string.offset_dp_value, prefs.statusBarOffsetY)
        }
    }

    private fun updateNetworkControlsEnabled(enabled: Boolean) {
        binding.switchStatusBarPill.isEnabled = enabled
        binding.switchDynamicIcon.isEnabled = enabled
        binding.sliderOffsetX.isEnabled = enabled
        binding.sliderOffsetY.isEnabled = enabled
        binding.btnResetPosition.isEnabled = enabled
    }

    private fun observeServiceState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    SystemMonitorService.isServiceRunning.collect { running ->
                        if (running) {
                            binding.tvServiceStatus.text =
                                getString(R.string.service_status_active)
                            binding.tvServiceStatus.setTextColor(
                                ContextCompat.getColor(this@MainActivity, R.color.emerald_primary)
                            )
                            binding.tvServiceDesc.text = getString(R.string.service_desc_active)
                        } else {
                            binding.tvServiceStatus.text =
                                getString(R.string.service_status_paused)
                            binding.tvServiceStatus.setTextColor(
                                ContextCompat.getColor(this@MainActivity, R.color.amber_warn)
                            )
                            binding.tvServiceDesc.text = getString(R.string.service_desc_paused)
                        }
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

    private fun refreshPermissionBadges() {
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
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermissionLauncher.launch(intent)
    }
}
