// Copyright (c) Tailscale Inc & contributors
// SPDX-License-Identifier: BSD-3-Clause
//
// Portions Copyright (c) BARGHEST
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// This file contains code originally from Tailscale (BSD-3-Clause)
// with modifications by BARGHEST. The modified version is licensed
// under AGPL-3.0-or-later. See LICENSE for details.
package com.barghest.mesh

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import android.system.OsConstants
import android.util.Log
import com.barghest.mesh.mdm.MDMSettings
import com.barghest.mesh.ui.model.Ipn
import com.barghest.mesh.ui.notifier.Notifier
import com.barghest.mesh.util.TSLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration

open class IPNService : VpnService() {
  private val TAG = "IPNService"
  private lateinit var app: App
  val scope = CoroutineScope(Dispatchers.IO)

  fun updateVpnStatus(status: Boolean) {
    app.getAppScopedViewModel().setVpnActive(status)
  }

  override fun onCreate() {
    super.onCreate()
    // grab app to make sure it initializes
    app = App.get()
    MeshnetSession.onState = ::onMeshnetState
    MeshnetSession.onForwardRequest = ::onForwardRequest
  }

  // MESHnet: called for each state of the MESHnet session, from a Go goroutine. The
  // service lives exactly as long as the session, so stop when the session ends.
  private fun onMeshnetState(state: String) {
    when (state) {
      "Connecting" -> {}
      "Connected" -> {
        updateVpnStatus(true)
      }
      else -> {
        updateVpnStatus(false)
        stopIfIdle()
      }
    }
  }

  private fun onForwardRequest(on: Boolean) {
    try {
      if (on && CaptureSession.isRunning) {
        Log.w(TAG, "forward request refused: capture running")
      } else if (on && !MeshnetSession.isForwarding) {
        startForwarding()
      }
      if (!on) MeshnetSession.stopForwarding()
    } catch (e: Exception) {
      Log.e(TAG, "forward request failed: ${e.message}")
    }
    MeshnetSession.reportForwarding()
  }

  private fun startForwarding() {
    val b = newBuilder()
    // made-up private addresses for the VPN interface.
    b.addAddress("10.111.222.1", 32)
    b.addAddress("fd00:6d65:7368::1", 128)
    b.addRoute("0.0.0.0", 0)
    b.addRoute("::", 0)
    // Keep the local network local (Android 13+ only; older versions send it to the server, which refuses it)
    for ((ip, bits) in listOf(
      "10.0.0.0" to 8, "172.16.0.0" to 12, "192.168.0.0" to 16,
      "169.254.0.0" to 16, "fc00::" to 7, "fe80::" to 10)) {
      b.excludeRoute(ip, bits)
    }
    b.addDNSServer("1.1.1.1")
    b.setMTU(1280) // must match MESHnet's forwardMTU
    val vpn = b.establishVpn()
    if (vpn == null) {
      Log.e(TAG, "VPN not established: permission not granted")
      return
    }
    if (!MeshnetSession.startForwarding(vpn)) Log.e(TAG, "forwarding did not start")
  }

  // MESHnet: connects with the pairing details the UI handed to MeshnetSession.
  // Returns false if there are none.
  private fun startMeshnet(): Boolean {
    val started = MeshnetSession.start()
    if (!started) TSLog.d(TAG, "no pending MESHnet pairing, nothing to connect")
    return started
  }

  private fun startCapture(duration: Duration?) {
    if (CaptureSession.isRunning) {
      Log.w(TAG, "capture already running")
      return
    }

    if (MeshnetSession.isForwarding) {
      Log.w(TAG, "capture refused: forwarding to the analyst")
      return
    }

    val b = newBuilder()
    b.addAddress("10.111.222.1", 32)
    b.addAddress("fd00:6d65:7368::1", 128)
    b.addRoute("0.0.0.0", 0)
    b.addRoute("::", 0)
    // No LAN exclusions: local traffic is dialled directly, so it can be captured too.
    // Use the network's own DNS servers, so the capture shows the device's normal lookups.
    val cm = getSystemService(ConnectivityManager::class.java)
    val lp = cm.getLinkProperties(cm.activeNetwork)
    lp?.dnsServers?.forEach { b.addDNSServer(it) }
    if (lp?.isPrivateDnsActive == true) Log.i(TAG, "Private DNS is on: lookups will show as encrypted traffic")
    b.setMTU(1280) // must match MESHnet's forwardMTU
    val vpn = b.establishVpn()
    if (vpn == null) {
      Log.e(TAG, "VPN not established: permission not granted")
      return
    }
    if (CaptureSession.start(this, vpn, duration) == null){
      Log.e(TAG, "capture did not start")
      return
    }
    if (duration != null) {
      scheduleCaptureStop(duration)
    }
  }

  private fun captureStopIntent(): PendingIntent =
    PendingIntent.getService(
      this, REQUEST_CAPTURE_STOP,
      Intent(this, IPNService::class.java).setAction(ACTION_STOP_CAPTURE),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

  // Fires even in deep sleep, where coroutine and Handler timers pause.
  private fun scheduleCaptureStop(d: Duration) {
    val am = getSystemService(AlarmManager::class.java)
    val at = SystemClock.elapsedRealtime() + d.toMillis()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
      am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, captureStopIntent())
    } else {
      Log.w(TAG, "exact alarms not allowed: capture may run over")
      am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, captureStopIntent())
    }
  }

  // Every way a capture ends goes through here, so no stale alarm is left behind.
  private fun stopCapture() {
    getSystemService(AlarmManager::class.java).cancel(captureStopIntent())
    CaptureSession.stop()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
      when (intent?.action) {
        ACTION_STOP_VPN -> {
          app.setWantRunning(false)
          close()
          START_NOT_STICKY
        }
        ACTION_RESTART_VPN -> {
          app.setWantRunning(false) {
            close()
            app.startVPN()
          }
          START_NOT_STICKY
        }
        ACTION_START_VPN -> {
          scope.launch { showForegroundNotification() }
          app.setWantRunning(true)

          if (!startMeshnet() ) {
            stopIfIdle()
          }
          // Not sticky: a restart could not reconnect, because a PIN works once.
          START_NOT_STICKY
        }
        ACTION_START_CAPTURE -> {
          scope.launch { showForegroundNotification() }
          val minutes = intent.getLongExtra(EXTRA_CAPTURE_MINUTES, 0)
          startCapture(if (minutes > 0) Duration.ofMinutes(minutes) else null)
          stopIfIdle() // the capture did not start: don't leave the service running
          START_NOT_STICKY
        }
        ACTION_STOP_CAPTURE -> {
          Log.d(TAG, "stop capture requested")
          stopCapture()
          stopIfIdle()
          START_NOT_STICKY
        }
        else -> {
          // Started by Android rather than the app: Always-On VPN ("android.net.VpnService"), or a restart.
          // Pairing details are never stored and a PIN works once, so there is nothing to reconnect with.#
          stopIfIdle()
          START_NOT_STICKY
        }
      }

  // The service runs while a MESHnet session or a capture is active.
  private fun stopIfIdle() {
    if (!MeshnetSession.isActive && !CaptureSession.isRunning) close()
  }

  fun close() {
    Notifier.setState(Ipn.State.Stopping)
    stopSelf()
    MeshnetSession.disconnect()
    Notifier.setState(Ipn.State.Stopped)
  }

  override fun onDestroy() {
    stopCapture()
    MeshnetSession.onState = null
    MeshnetSession.onForwardRequest = null
    close()
    updateVpnStatus(false)
    super.onDestroy()
  }

  override fun onRevoke() {
    stopCapture()
    MeshnetSession.stopForwarding()
    close()
    updateVpnStatus(false)
    super.onRevoke()
  }

  private fun showForegroundNotification(
      hideDisconnectAction: Boolean,
      exitNodeName: String? = null
  ) {
    try {
      startForeground(
          UninitializedApp.STATUS_NOTIFICATION_ID,
          UninitializedApp.get().buildStatusNotification(true, hideDisconnectAction, exitNodeName))
    } catch (e: Exception) {
      TSLog.e(TAG, "Failed to start foreground service: $e")
    }
  }

  private fun showForegroundNotification() {
    val hideDisconnectAction = MDMSettings.forceEnabled.flow.value.value
    val exitNodeName = UninitializedApp.getExitNodeName(Notifier.prefs.value, Notifier.netmap.value)
    showForegroundNotification(hideDisconnectAction, exitNodeName)
  }

  private fun configIntent(): PendingIntent {
    return PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  }

  private fun disallowApp(b: Builder, name: String) {
    try {
      b.addDisallowedApplication(name)
    } catch (e: PackageManager.NameNotFoundException) {
      TSLog.d(TAG, "Failed to add disallowed application: $e")
    }
  }

  fun newBuilder(): VPNServiceBuilder {
    val b: Builder =
        Builder()
            .setConfigureIntent(configIntent())
            .allowFamily(OsConstants.AF_INET)
            .allowFamily(OsConstants.AF_INET6)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      b.setMetered(false) // Inherit the metered status from the underlying networks.
    }
    b.setUnderlyingNetworks(null) // Use all available networks.

    val includedPackages: List<String> =
        MDMSettings.includedPackages.flow.value.value?.split(",")?.map { it.trim() } ?: emptyList()
    if (includedPackages.isNotEmpty()) {
      // If an admin defined a list of packages that are exclusively allowed to be used via
      // Tailscale,
      // then only allow those apps.
      for (packageName in includedPackages) {
        TSLog.d(TAG, "Including app: $packageName")
        b.addAllowedApplication(packageName)
      }
    } else {
      // Otherwise, prevent certain apps from getting their traffic + DNS routed via Tailscale:
      // - any app that the user manually disallowed in the GUI
      // - any app that we disallowed via hard-coding
      for (disallowedPackageName in UninitializedApp.get().disallowedPackageNames()) {
        TSLog.d(TAG, "Disallowing app: $disallowedPackageName")
        disallowApp(b, disallowedPackageName)
      }

      // MESHnet: tailcat's own traffic must not go into the VPN it carries
      disallowApp(b, packageName)
    }

    return VPNServiceBuilder(b)
  }

  companion object {
    const val ACTION_START_VPN = "com.barghest.mesh.START_VPN"
    const val ACTION_STOP_VPN = "com.barghest.mesh.STOP_VPN"
    const val ACTION_RESTART_VPN = "com.barghest.mesh.RESTART_VPN"
    const val ACTION_START_CAPTURE = "com.barghest.mesh.START_CAPTURE"
    const val ACTION_STOP_CAPTURE = "com.barghest.mesh.STOP_CAPTURE"
    const val EXTRA_CAPTURE_MINUTES = "com.barghest.mesh.CAPTURE_MINUTES" // 0 or absent: until stopped
    private const val REQUEST_CAPTURE_STOP = 1
  }
}
