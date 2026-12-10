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

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.RestrictionsManager
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration.SCREENLAYOUT_SIZE_LARGE
import android.content.res.Configuration.SCREENLAYOUT_SIZE_MASK
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.DocumentsContract
import android.provider.Settings
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.registerForActivityResult
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.barghest.mesh.mdm.MDMSettings
import com.barghest.mesh.mdm.ShowHide
import com.barghest.mesh.ui.theme.AppTheme
import com.barghest.mesh.ui.util.universalFit
import com.barghest.mesh.ui.model.Ipn
import com.barghest.mesh.ui.view.ADBSetup
import com.barghest.mesh.ui.view.mesh.MeshFlow
import com.barghest.mesh.ui.view.mesh.MeshLiveEnv
import com.barghest.mesh.ui.view.mesh.MeshOnboarding
import com.barghest.mesh.ui.view.mesh.MeshDefaults
import com.barghest.mesh.ui.view.AboutView
import com.barghest.mesh.ui.view.DeviceInfoView
import com.barghest.mesh.ui.view.HealthView
import com.barghest.mesh.ui.view.LoginWithAuthKeyView
import com.barghest.mesh.ui.view.MDMSettingsDebugView
import com.barghest.mesh.ui.view.MainView
import com.barghest.mesh.ui.view.MainViewNavigation
import com.barghest.mesh.ui.view.NotificationsView
import com.barghest.mesh.ui.view.PeerDetails
import com.barghest.mesh.ui.view.PermissionsView
import com.barghest.mesh.ui.view.PrimaryActionButton
import com.barghest.mesh.ui.view.SearchView
import com.barghest.mesh.ui.view.SettingsView
import com.barghest.mesh.ui.view.SplitTunnelAppPickerView
import com.barghest.mesh.ui.view.SubnetRoutingView
import com.barghest.mesh.ui.view.TaildropDirView
import com.barghest.mesh.ui.view.TaildropDirectoryPickerPrompt
import com.barghest.mesh.ui.view.TailnetLockSetupView
import com.barghest.mesh.ui.view.UserSwitcherNav
import com.barghest.mesh.ui.view.UserSwitcherView
import com.barghest.mesh.ui.view.onboarding.QRScanStep
import com.barghest.mesh.ui.viewModel.AppViewModel
import com.barghest.mesh.ui.viewModel.LoginWithAuthKeyViewModel
import com.barghest.mesh.ui.viewModel.MainViewModel
import com.barghest.mesh.ui.viewModel.MainViewModelFactory
import com.barghest.mesh.ui.viewModel.PermissionsViewModel
import com.barghest.mesh.ui.viewModel.PingViewModel
import com.barghest.mesh.ui.viewModel.SettingsNav
import com.barghest.mesh.util.ShareFileHelper
import com.barghest.mesh.util.TSLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import androidx.core.net.toUri

class MainActivity : ComponentActivity() {
    private lateinit var navController: NavHostController
    private lateinit var vpnPermissionLauncher: ActivityResultLauncher<Intent>
    private lateinit var capturePermissionLauncher: ActivityResultLauncher<Intent>
    private lateinit var exactAlarmLauncher: ActivityResultLauncher<Intent>
    private lateinit var exportLauncher: ActivityResultLauncher<String>
    private var pendingExport: File? = null
    private lateinit var appViewModel: AppViewModel
    private lateinit var viewModel: MainViewModel

    val permissionsViewModel: PermissionsViewModel by viewModels()

    companion object {
        private const val TAG = "Main Activity"
        private const val START_AT_ROOT = "startAtRoot"
    }

    private var pendingMeshAction: (() -> Unit)? = null
    private var hasPendingMeshIntent by mutableStateOf(false)
    private var showPinDialog by mutableStateOf(false)
    private var pinDialogCallback: ((String) -> Unit)? = null
    private var showQRScanFromHome by mutableStateOf(false)
    private var adbWifiEnabled by mutableStateOf(false)
    private var pendingCaptureMinutes = 0L

    private fun Context.isLandscapeCapable(): Boolean =
        (resources.configuration.screenLayout and SCREENLAYOUT_SIZE_MASK) >=
            SCREENLAYOUT_SIZE_LARGE

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @SuppressLint("SourceLockedOrientationActivity")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
	
        // grab app to make sure it initializes
        App.get()
        appViewModel = (application as App).getAppScopedViewModel()
        viewModel =
            ViewModelProvider(
                this,
                MainViewModelFactory(appViewModel),
            ).get(MainViewModel::class.java)

        val rm = getSystemService(Context.RESTRICTIONS_SERVICE) as RestrictionsManager
        MDMSettings.update(App.get(), rm)
        if (MDMSettings.onboardingFlow.flow.value.value == ShowHide.Hide ||
            MDMSettings.authKey.flow.value.value != null
        ) {
            setIntroScreenViewed(true)
        }
        // (jonathan) TODO: Force the app to be portrait on small screens until we have
        // proper landscape layout support
        if (!isLandscapeCapable()) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        installSplashScreen()
        vpnPermissionLauncher =
            registerForActivityResult(VpnPermissionContract()) { granted ->
                if (granted) {
                    TSLog.d("VpnPermission", "VPN permission granted")
                    appViewModel.setVpnPrepared(true)
                    App.get().startVPN()
                } else {
                    if (isAnotherVpnActive(this)) {
                        TSLog.d("VpnPermission", "Another VPN is likely active")
                        showOtherVPNConflictDialog()
                    } else {
                        TSLog.d("VpnPermission", "Permission was denied by the user")
                        appViewModel.setVpnPrepared(false)

                        AlertDialog
                            .Builder(this)
                            .setTitle(R.string.vpn_permission_needed)
                            .setMessage(R.string.vpn_explainer)
                            .setPositiveButton(R.string.try_again) { _, _ ->
                                viewModel.showVPNPermissionLauncherIfUnauthorized()
                            }.setNegativeButton(R.string.cancel, null)
                            .show()
                    }
                }
            }
        capturePermissionLauncher =
            registerForActivityResult(VpnPermissionContract()) { granted ->
                if (granted) {
                    appViewModel.setVpnPrepared(true)
                    App.get().startCapture(pendingCaptureMinutes)
                } else {
                    TSLog.d("VpnPermission", "capture: permission denied")
                }
            }
        exactAlarmLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                startCaptureWithVpnConsent(pendingCaptureMinutes)
            }
        exportLauncher =
            registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.tcpdump.pcap")) { uri ->
                val file = pendingExport
                pendingExport = null
                if (uri == null || file == null) return@registerForActivityResult // user cancelled
                lifecycleScope.launch(Dispatchers.IO) {
                    val ok = try {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            file.inputStream().use { it.copyTo(out) }
                        } != null
                    } catch (e: Exception) {
                        TSLog.e("CaptureExport", "export of ${file.name} failed: ${e.message}")
                        false
                    }
                    // Don't leave a half-written copy behind.
                    if (!ok) runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@MainActivity,
                            if (ok) R.string.mesh_captures_exported else R.string.mesh_captures_export_failed,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        viewModel.setVpnPermissionLauncher(vpnPermissionLauncher)
        val directoryPickerLauncher =
            registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
                if (uri != null) {
                    try {
                        // Try to take persistable permissions for both read and write.
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    } catch (e: SecurityException) {
                        TSLog.e("MainActivity", "Failed to persist permissions: $e")
                    }
                    // Check if write permission is actually granted.
                    val writePermission =
                        this.checkUriPermission(
                            uri,
                            Process.myPid(),
                            Process.myUid(),
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    if (writePermission == PackageManager.PERMISSION_GRANTED) {
                        TSLog.d("MainActivity", "Write permission granted for $uri")

                        lifecycleScope.launch(Dispatchers.IO) {
                            try {
                                TaildropDirectoryStore.saveFileDirectory(uri)
                                permissionsViewModel.refreshCurrentDir()
                                ShareFileHelper.notifyDirectoryReady()
                                ShareFileHelper.setUri(uri.toString())
                            } catch (e: Exception) {
                                TSLog.e("MainActivity", "Failed to set Taildrop root: $e")
                            }
                        }
                    } else {
                        TSLog.d(
                            "MainActivity",
                            "Write access not granted for $uri. Falling back to internal storage.",
                        )
                        // Don't save directory URI and fall back to internal storage.
                    }
                } else {
                    TSLog.d(
                        "MainActivity",
                        "Taildrop directory not saved. Will fall back to internal storage.",
                    )
                    // Fall back to internal storage.
                }
            }

        appViewModel.directoryPickerLauncher = directoryPickerLauncher

        // Check if device is rooted and alert if so
        // We do not want to abort, but we do want the analyst to be able to decide what to do next
        val rooted = RootUtil.isDeviceRooted
        val builder = AlertDialog.Builder(this)

        setContent {
            var showDialog by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                appViewModel.triggerDirectoryPicker.collect {
                    showDialog = true
                }
            }

            if (rooted) {
                builder.setTitle("Device is rooted")
                builder.setMessage("Rooted devices are less secure. If this is expected, please continue; otherwise check with whoever runs the authority node")
                builder.show()
            }

            if (showDialog) {
                AppTheme {
                    AlertDialog(
                        onDismissRequest = {
                            showDialog = false
                            appViewModel.directoryPickerLauncher?.launch(null)
                        },
                        title = {
                            Text(text = stringResource(id = R.string.taildrop_directory_picker_title))
                        },
                        text = { TaildropDirectoryPickerPrompt() },
                        confirmButton = {
                            PrimaryActionButton(
                                onClick = {
                                    showDialog = false
                                    appViewModel.directoryPickerLauncher?.launch(null)
                                },
                            ) {
                                Text(text = stringResource(id = R.string.taildrop_directory_picker_button))
                            }
                        },
                    )
                }
            }

            navController = rememberNavController()

            AppTheme {
                Surface(color = MaterialTheme.colorScheme.inverseSurface) {
                    // Background for the letterbox
                    Surface(modifier = Modifier.universalFit()) {
                        // Letterbox for AndroidTV
                        // Redesigned client is the home; the legacy UI stays under Settings → Advanced.
                        val startDest = if (isIntroScreenViewedSet()) "meshFlow" else "onboarding"
                        NavHost(
                            navController = navController,
                            startDestination = startDest,
                            enterTransition = {
                                slideInHorizontally(
                                    animationSpec = tween(190, easing = LinearOutSlowInEasing),
                                    initialOffsetX = { it },
                                ) +
                                    fadeIn(
                                        animationSpec =
                                            tween(200, easing = LinearOutSlowInEasing),
                                    )
                            },
                            exitTransition = {
                                slideOutHorizontally(
                                    animationSpec = tween(190, easing = LinearOutSlowInEasing),
                                    targetOffsetX = { -it },
                                ) +
                                    fadeOut(
                                        animationSpec =
                                            tween(200, easing = LinearOutSlowInEasing),
                                    )
                            },
                            popEnterTransition = {
                                slideInHorizontally(
                                    animationSpec = tween(190, easing = LinearOutSlowInEasing),
                                    initialOffsetX = { -it },
                                ) +
                                    fadeIn(
                                        animationSpec =
                                            tween(200, easing = LinearOutSlowInEasing),
                                    )
                            },
                            popExitTransition = {
                                slideOutHorizontally(
                                    animationSpec = tween(190, easing = LinearOutSlowInEasing),
                                    targetOffsetX = { it },
                                ) +
                                    fadeOut(
                                        animationSpec =
                                            tween(200, easing = LinearOutSlowInEasing),
                                    )
                            },
                        ) {
                            // Pop to [route] if present, else pop one level (these screens are also reached from meshFlow).
                            fun backTo(route: String): () -> Unit =
                                {
                                    if (!navController.popBackStack(route = route, inclusive = false)) {
                                        navController.popBackStack()
                                    }
                                }

                            val mainViewNav =
                                MainViewNavigation(
                                    onNavigateToSettings = { navController.navigate("settings") },
                                    onNavigateToPeerDetails = {
                                        navController.navigate("peerDetails/${it.StableID}")
                                    },
                                    onNavigateToHealth = { navController.navigate("health") },
                                    onNavigateToSearch = {
                                        viewModel.enableSearchAutoFocus()
                                        navController.navigate("search")
                                    },
                                    onNavigateToAuthKey = { navController.navigate("loginWithAuthKey") },
                                    onNavigateToADBSetup = { navController.navigate("ADBSetup") },
                                    onNavigateToDeviceInfo = { navController.navigate("deviceInfo") },
                                    onUploadQR = { showQRScanFromHome = true },
                                )
                            val settingsNav =
                                SettingsNav(
                                    onNavigateToBugReport = { navController.navigate("bugReport") },
                                    onNavigateToAbout = { navController.navigate("about") },
                                    onNavigateToSplitTunneling = { navController.navigate("splitTunneling") },
                                    onNavigateToTailnetLock = { navController.navigate("tailnetLock") },
                                    onNavigateToSubnetRouting = { navController.navigate("subnetRouting") },
                                    onNavigateToMDMSettings = { navController.navigate("mdmSettings") },
                                    onNavigateToManagedBy = { navController.navigate("managedBy") },
                                    onNavigateToUserSwitcher = { navController.navigate("userSwitcher") },
                                    onNavigateToPermissions = { navController.navigate("permissions") },
                                    onBackToSettings = backTo("settings"),
                                    onNavigateBackHome = backTo("main"),
                                )
                            val userSwitcherNav =
                                UserSwitcherNav(
                                    backToSettings = backTo("settings"),
                                    onNavigateHome = backTo("main"),
                                )
                            composable(
                                "main",
                                enterTransition = { fadeIn(animationSpec = tween(150)) },
                            ) {
                                MainView(
                                    loginAtUrl = { _ -> },
                                    navigation = mainViewNav,
                                    viewModel = viewModel,
                                    appViewModel = appViewModel,
                                )
                            }
                            composable("search") {
                                val autoFocus = viewModel.autoFocusSearch
                                SearchView(
                                    viewModel = viewModel,
                                    navController = navController,
                                    onNavigateBack = { navController.popBackStack() },
                                    autoFocus = autoFocus,
                                )
                            }
                            composable("settings") {
                                SettingsView(settingsNav = settingsNav, appViewModel = appViewModel)
                            }
                            composable("health") { HealthView(backTo("main")) }
                            composable(
                                "peerDetails/{nodeId}",
                                arguments =
                                    listOf(
                                        navArgument("nodeId") {
                                            type = NavType.StringType
                                        },
                                    ),
                            ) {
                                PeerDetails(
                                    { navController.popBackStack() },
                                    it.arguments?.getString("nodeId") ?: "",
                                    PingViewModel(),
                                )
                            }
                            composable("splitTunneling") { SplitTunnelAppPickerView(backTo("settings")) }
                            composable("tailnetLock") { TailnetLockSetupView(backTo("settings")) }
                            composable("subnetRouting") { SubnetRoutingView(backTo("settings")) }
                            composable("about") { AboutView(backTo("settings")) }
                            composable("mdmSettings") { MDMSettingsDebugView(backTo("settings")) }
                            composable("userSwitcher") { UserSwitcherView(userSwitcherNav) }
                            composable("permissions") {
                                PermissionsView(
                                    backTo("settings"),
                                    { navController.navigate("taildropDir") },
                                    { navController.navigate("notifications") },
                                )
                            }
                            composable("taildropDir") {
                                TaildropDirView(
                                    backTo("permissions"),
                                    directoryPickerLauncher,
                                    permissionsViewModel,
                                )
                            }
                            composable("notifications") {
                                NotificationsView(backTo("permissions"), ::openApplicationSettings)
                            }
                            composable("loginWithAuthKey") {
                                LoginWithAuthKeyView(
                                    onNavigateHome = backTo("main"),
                                    backToSettings = backTo("main"),
                                )
                            }
                            composable("onboarding") {
                                MeshOnboarding(
                                    pendingLink = hasPendingMeshIntent,
                                    onDone = {
                                        setIntroScreenViewed(true)
                                        navController.navigate("meshFlow") {
                                            popUpTo("onboarding") { inclusive = true }
                                        }
                                        val action = pendingMeshAction
                                        pendingMeshAction = null
                                        hasPendingMeshIntent = false
                                        lifecycleScope.launch {
                                            delay(400)
                                            action?.invoke()
                                        }
                                    },
                                )
                            }
                            composable("ADBSetup") {
                                ADBSetup(
                                    onNavigateHome = {
                                        navController.navigate("main")
                                    },
                                )
                            }
                            // Redesigned client wired to live IPN state (some fields still sample values).
                            composable("meshFlow") {
                                val ipnState by viewModel.ipnState.collectAsState(initial = Ipn.State.NoState)
                                val vpnActive by appViewModel.vpnActive.collectAsState(initial = false)
                                val netmap by viewModel.netmap.collectAsState(initial = null)
                                val recording by CaptureSession.state.collectAsState()
                                // Map IPN state -> UI env once per backend change, not on every recomposition,
                                // so MeshFlow's subtree can skip while a session streams netmap updates.
                                val env = remember(ipnState, vpnActive, netmap, adbWifiEnabled, recording) {
                                    val peer = netmap?.Peers?.firstOrNull()
                                    val analyst = peer?.let {
                                        MeshDefaults.analyst.copy(
                                            name = it.ComputedName ?: MeshDefaults.analyst.name,
                                            ip = it.primaryIPv4Address ?: MeshDefaults.analyst.ip,
                                        )
                                    }
                                    MeshLiveEnv(
                                        connected = ipnState == Ipn.State.Running && vpnActive,
                                        analyst = analyst,
                                        adbReady = adbWifiEnabled,
                                        onStartSession = { showQRScanFromHome = true },
                                        onEndSession = { viewModel.toggleVpn(desiredState = false) },
                                        onOpenSplitTunnel = { navController.navigate("splitTunneling") },
                                        capturing = recording != null,
                                        onStartCapture = {startCapture(it)},
                                        onStopCapture = { App.get().stopCapture() },
                                        onExportCapture = {exportCapture(it)},
                                    )
                                }
                                MeshFlow(env = env, onExit = { moveTaskToBack(true) })
                            }
                            composable("deviceInfo") {
                                DeviceInfoView(backTo("main"))
                            }
                        }
                        // if (isIntroScreenViewedSet()) {
                        // navController.navigate("intro")
                        //  setIntroScreenViewed(true)
                    }
                }
                if (showPinDialog) {
                    PinEntryDialog(
                        onConfirm = { pin ->
                            showPinDialog = false
                            pinDialogCallback?.invoke(pin)
                            pinDialogCallback = null
                        },
                        onDismiss = {
                            showPinDialog = false
                            pinDialogCallback = null
                        },
                    )
                }
                if (showQRScanFromHome) {
                    QRScanStep(
                        onScanned = { uri ->
                            showQRScanFromHome = false
                            // MESHnet: a mesh:// link is the old encrypted provisioning
                            // payload. Anything else is a MESHnet server address, paired
                            // with the PIN shown on the analyst's screen.
                            if (uri.startsWith("mesh://")) {
                                processMeshUri(Uri.parse(uri))
                            } else {
                                pinInput { pin ->
                                    // IPNService runs the session. It needs VPN
                                    // consent before it can start in the foreground.
                                    MeshnetSession.prepare(uri, pin)
                                    viewModel.showVPNPermissionLauncherIfUnauthorized()
                                }
                            }
                        },
                        onSkip = { showQRScanFromHome = false },
                    )
                }
            }
        }
    }

    private fun showOtherVPNConflictDialog() {
        AlertDialog
            .Builder(this)
            .setTitle(R.string.vpn_permission_denied)
            .setMessage(R.string.multiple_vpn_explainer)
            .setPositiveButton(R.string.go_to_settings) { _, _ ->
                // Intent to open the VPN settings
                val intent = Intent(Settings.ACTION_VPN_SETTINGS)
                startActivity(intent)
            }.setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun isAnotherVpnActive(context: Context): Boolean {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetwork
        if (activeNetwork != null) {
            val networkCapabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
            if (networkCapabilities != null &&
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) {
                return true
            }
        }
        return false
    }

    private fun pinInput(onPinEntered: (String) -> Unit) {
        pinDialogCallback = onPinEntered
        showPinDialog = true
    }

    private fun attemptProvision(
        pin: String,
        salt: ByteArray,
        iv: ByteArray,
        cipherText: ByteArray,
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val jsonString = IntentCrypto.decrypt(pin, salt, iv, cipherText)
                val json = JSONObject(jsonString)
                val key = json.getString("key")
                val url = json.getString("url")
                // TODO: instantiate via ViewModelProvider(this) to tie viewModelScope to lifecycle after testing
                val vm = LoginWithAuthKeyViewModel()
                vm.loginWithCustomControlURL(url) { result ->
                    result.onSuccess {
                        vm.loginWithAuthKey(key) { authResult ->
                            authResult.onSuccess {
                                lifecycleScope.launch(Dispatchers.Main) {
                                    viewModel.showVPNPermissionLauncherIfUnauthorized()
                                }
                            }
                            authResult.onFailure {
                                Log.e("MainActivity", "loginWithAuthKey failed: $it")
                                lifecycleScope.launch(Dispatchers.Main) {
                                    AlertDialog
                                        .Builder(this@MainActivity)
                                        .setMessage("Automatic setup failed, please enter your control URL and auth key manually")
                                        .setPositiveButton("Ok", null)
                                        .show()
                                }
                            }
                        }
                    }
                    result.onFailure {
                        Log.e("MainActivity", "loginWithCustomControlURL failed: $it")
                        lifecycleScope.launch(Dispatchers.Main) {
                            AlertDialog
                                .Builder(this@MainActivity)
                                .setMessage("Automatic setup failed, please enter your control URL and auth key manually")
                                .setPositiveButton("Ok", null)
                                .show()
                        }
                    }
                }
            } catch (e: IllegalArgumentException) {
                Log.e("MainActivity", "Invalid PIN format: $e")
                withContext(Dispatchers.Main) {
                    AlertDialog
                        .Builder(this@MainActivity)
                        .setTitle("Invalid PIN")
                        .setMessage("The PIN format is invalid. Please check the PIN and try again.")
                        .setPositiveButton("Try again") { _, _ ->
                            pinInput { newPin ->
                                attemptProvision(newPin, salt, iv, cipherText)
                            }
                        }.setNegativeButton("Cancel", null)
                        .show()
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "Decryption failed, wrong pin?: $e")
                withContext(Dispatchers.Main) {
                    AlertDialog
                        .Builder(this@MainActivity)
                        .setTitle("Wrong PIN")
                        .setMessage("Decryption failed, please try again")
                        .setPositiveButton("Try again") { _, _ ->
                            pinInput { newPin ->
                                attemptProvision(newPin, salt, iv, cipherText)
                            }
                        }.setNegativeButton("Cancel", null)
                        .show()
                }
            }
        }
    }

    private fun startCaptureWithVpnConsent(minutes: Long = 0) {
        val consent = VpnService.prepare(this)
        if (consent != null) {
            pendingCaptureMinutes = minutes
            capturePermissionLauncher.launch(consent)
        } else {
            App.get().startCapture(minutes)
        }
    }

    private fun startCapture(minutes: Long = 0) {
        if (minutes > 0 &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
            pendingCaptureMinutes = minutes
            AlertDialog.Builder(this)
                .setTitle(R.string.capture_exact_alarm_title)
                .setMessage(R.string.capture_exact_alarm_body)
                .setPositiveButton(R.string.capture_exact_alarm_allow) { _, _ ->
                    exactAlarmLauncher.launch(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:$packageName".toUri()))
                }
                .setNegativeButton(R.string.capture_exact_alarm_skip) { _, _ ->
                    startCaptureWithVpnConsent(minutes)
                }
                .show()
            return
        }
        startCaptureWithVpnConsent(minutes)
    }

    private fun exportCapture(file: File) {
        pendingExport = file
        exportLauncher.launch(file.name) // suggested name in the save dialog
    }

    private fun processMeshUri(uri: Uri) {
        val blob =
            uri.getQueryParameter("d") ?: run {
                Log.e("MainActivity", "mesh intent: missing payload")
                return
            }
        val decodedBlob = try {
            val decoded = Base64.decode(blob, Base64.URL_SAFE or Base64.NO_WRAP)
            require(decoded.size >= 28) { "IntentURI blob incorrect size" }
            decoded
        } catch (e: Exception) {
            Log.e("MainActivity", "mesh intent: malformed payload: $e")
            AlertDialog
                .Builder(this)
                .setTitle("Invalid Link")
                .setMessage("The MESH link appears to be malformed and cannot be processed.")
                .setPositiveButton("Ok", null)
                .show()
            return
        }
        val salt = decodedBlob.copyOfRange(0, 16)
        val iv = decodedBlob.copyOfRange(16, 28)
        val cipherText = decodedBlob.copyOfRange(28, decodedBlob.size)
        val action = { pinInput { pin -> attemptProvision(pin, salt, iv, cipherText) } }
        if (!isIntroScreenViewedSet()) {
            pendingMeshAction = action
            hasPendingMeshIntent = true
            return
        }
        action()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(START_AT_ROOT, false)) {
            if (this::navController.isInitialized) {
                val previousEntry = navController.previousBackStackEntry
                TSLog.d("MainActivity", "onNewIntent: previousBackStackEntry = $previousEntry")
                if (previousEntry != null) {
                    navController.popBackStack(route = "main", inclusive = false)
                } else {
                    TSLog.e("MainActivity", "onNewIntent: No previous back stack entry, navigating directly to 'main'")
                    navController.navigate("main") { popUpTo("main") { inclusive = true } }
                }
            }
        }
    }

    // Wireless debugging is the channel the analyst uses to attach over Wi-Fi; read the
    // real OS setting so the Home card reflects actual state, not an in-app guess.
    private fun isWirelessDebuggingOn(): Boolean =
        try {
            Settings.Global.getInt(contentResolver, "adb_wifi_enabled", 0) == 1
        } catch (e: Exception) {
            false
        }

    // Keeps the card live while the app is in front, e.g. when the authority node turns
    // wireless debugging off remotely.
    private val adbWifiObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            adbWifiEnabled = isWirelessDebuggingOn()
        }
    }

    override fun onPause() {
        super.onPause()
        contentResolver.unregisterContentObserver(adbWifiObserver)
    }

    override fun onResume() {
        super.onResume()
        adbWifiEnabled = isWirelessDebuggingOn()
        contentResolver.registerContentObserver(Settings.Global.getUriFor("adb_wifi_enabled"), false, adbWifiObserver)
        val restrictionsManager =
            this.getSystemService(Context.RESTRICTIONS_SERVICE) as RestrictionsManager
        lifecycleScope.launch(Dispatchers.IO) {
            MDMSettings.update(
                App.get(),
                restrictionsManager,
            )
        }
    }

    override fun onStop() {
        super.onStop()
        val restrictionsManager =
            this.getSystemService(Context.RESTRICTIONS_SERVICE) as RestrictionsManager
        lifecycleScope.launch(Dispatchers.IO) {
            MDMSettings.update(
                App.get(),
                restrictionsManager,
            )
        }
    }

    private fun openApplicationSettings() {
        val intent =
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun isIntroScreenViewedSet(): Boolean =
        getSharedPreferences("introScreen", Context.MODE_PRIVATE)
            .getBoolean("seen", false)

    private fun setIntroScreenViewed(seen: Boolean) {
        getSharedPreferences("introScreen", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("seen", seen)
            .apply()
    }
}

@Composable
private fun PinEntryDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Black),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "PIN Required",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Enter the 6-digit PIN shown on the authority node",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { input ->
                        if (input.length <= 6 && input.all { it.isDigit() }) {
                            pin = input
                            isError = false
                        }
                    },
                    singleLine = true,
                    isError = isError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            "000000",
                            fontFamily = FontFamily.Monospace,
                            color = Color.White.copy(alpha = 0.3f),
                        )
                    },
                )
                if (isError) {
                    Text(
                        text = "Must be exactly 6 digits",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text("Cancel", fontFamily = FontFamily.Monospace)
                    }
                    Button(
                        onClick = {
                            if (pin.length == 6) {
                                onConfirm(pin)
                            } else {
                                isError = true
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(
                            "Confirm",
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

class VpnPermissionContract : ActivityResultContract<Intent, Boolean>() {
    override fun createIntent(
        context: Context,
        input: Intent,
    ): Intent = input

    override fun parseResult(
        resultCode: Int,
        intent: Intent?,
    ): Boolean = resultCode == Activity.RESULT_OK
}

// /TODO utilise this, this should also move to outside of main
object RootUtil {
    val isDeviceRooted: Boolean
        get() = checkTags() || checkCommonBinaries() || runtimeCheck() || isSELinuxEnforcing()

    private fun checkTags(): Boolean {
        val buildTags = android.os.Build.TAGS
        return buildTags != null && buildTags.contains("test-keys")
    }

    private fun checkCommonBinaries(): Boolean {
        val paths =
            arrayOf(
                "/system/app/Superuser.apk",
                "/sbin/su",
                "/system/bin/su",
                "/system/xbin/su",
                "/data/local/xbin/su",
                "/data/local/bin/su",
                "/system/sd/xbin/su",
                "/system/bin/failsafe/su",
                "/data/local/su",
                "/su/bin/su",
            )
        return paths.any { File(it).exists() }
    }

    private fun runtimeCheck(): Boolean =
        try {
            val process =
                Runtime.getRuntime().exec(arrayOf("/system/xbin/which", "su"))
            BufferedReader(InputStreamReader(process.inputStream)).use { it.readLine() != null }
        } catch (_: Throwable) {
            false
        }

    private fun isSELinuxEnforcing(): Boolean =
        try {
            val process = Runtime.getRuntime().exec("getenforce")
            val result =
                BufferedReader(InputStreamReader(process.inputStream)).use { it.readLine() }
            result.equals("Enforcing", ignoreCase = true)
        } catch (e: Exception) {
            try {
                val enforceFile = File("/sys/fs/selinux/enforce")
                if (enforceFile.exists()) {
                    enforceFile
                        .readText()
                        .trim() == "1"
                } else {
                    false
                }
            } catch (_: Exception) {
                false
            }
        }
}
