package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.firebase.CloudSyncRepository
import com.example.firebase.configureAppCheck
import com.example.firebase.signOutFromFirebase
import com.example.ui.navigation.AppRoute
import com.example.ui.screens.AboutAppScreen
import com.example.ui.screens.AiAudioCoachScreen
import com.example.ui.screens.AudioSourcesScreen
import com.example.ui.screens.AudioStreamingScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ConnectDevicesScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DeviceSettingsScreen
import com.example.ui.screens.QrScannerScreen
import com.example.ui.screens.SyncSettingsScreen
import com.example.ui.screens.VolumeControlsScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.FamSoundTrackerTheme
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.viewmodel.AiAudioCoachViewModel
import com.example.ui.viewmodel.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase operations
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            FamSoundTrackerTheme {
                FamSoundTrackerApp(activity = this)
            }
        }
    }
}

private data class TopNavItem(
    val route: AppRoute,
    val label: String,
    val icon: ImageVector,
    val tag: String
)

private val PrimaryNavItems = listOf(
    TopNavItem(AppRoute.Dashboard, "Dashboard", Icons.Rounded.Dashboard, "nav_dashboard"),
    TopNavItem(AppRoute.ConnectDevices, "Connect", Icons.Rounded.Link, "nav_connect"),
    TopNavItem(AppRoute.AudioStreaming, "Stream", Icons.Rounded.GraphicEq, "nav_stream"),
    TopNavItem(AppRoute.VolumeControls, "Volumes", Icons.AutoMirrored.Rounded.VolumeUp, "nav_volumes"),
    TopNavItem(AppRoute.SyncSettings, "Sync", Icons.Rounded.Sync, "nav_sync")
)

@Composable
fun FamSoundTrackerApp(
    activity: ComponentActivity? = null
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val authListener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(authListener)
        onDispose {
            Firebase.auth.removeAuthStateListener(authListener)
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        key(user.uid) {
            AuthenticatedFamSoundApp(
                activity = activity,
                user = user
            )
        }
    }
}

@Composable
private fun AuthenticatedFamSoundApp(
    activity: ComponentActivity?,
    user: FirebaseUser
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val authScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: MainViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val db = FirebaseFirestore.getInstance(
                    appContext.getString(R.string.firestore_database_id)
                )
                MainViewModel(
                    appContext = appContext,
                    cloudRepo = CloudSyncRepository(db),
                    currentUserId = user.uid,
                    userDisplayName = user.displayName?.takeIf { it.isNotBlank() } ?: "Studio User",
                    userEmail = user.email
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Foreground service works even if user declines, though persistent controls are hidden */ }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val keepAwake = uiState.devicePrefs.keepScreenAwakeWhileStreaming && uiState.isStreamActive
    LaunchedEffect(uiState.devicePrefs.hasCompletedWelcome, currentDest) {
        if (uiState.devicePrefs.hasCompletedWelcome &&
            currentDest?.hasRoute(AppRoute.Welcome::class) == true
        ) {
            navController.navigate(AppRoute.Dashboard) {
                popUpTo<AppRoute.Welcome> { inclusive = true }
            }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setAppInForeground(true)
                Lifecycle.Event.ON_PAUSE -> viewModel.setAppInForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setAppInForeground(false)
        }
    }
    DisposableEffect(keepAwake) {
        if (keepAwake) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val showPrimaryNavBar = currentDest?.let { dest ->
        PrimaryNavItems.any { dest.hasRoute(it.route::class) }
    } ?: false

    fun navigateTopLevel(route: AppRoute) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        val useRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (showPrimaryNavBar && useRail) {
                NavigationRail(
                    containerColor = ObsidianSurface,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    PrimaryNavItems.forEach { item ->
                        val selected = currentDest.hasRoute(item.route::class)
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(item.route) },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) },
                            modifier = Modifier.testTag(item.tag),
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = NeonPurple,
                                selectedTextColor = ElectricViolet,
                                indicatorColor = ObsidianElevated
                            )
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = ObsidianBlack,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (showPrimaryNavBar && !useRail) {
                        NavigationBar(
                            containerColor = ObsidianSurface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            PrimaryNavItems.forEach { item ->
                                val selected = currentDest.hasRoute(item.route::class)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(item.route) },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    label = { Text(item.label, maxLines = 1) },
                                    modifier = Modifier.testTag(item.tag),
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = NeonPurple,
                                        selectedTextColor = ElectricViolet,
                                        indicatorColor = ObsidianElevated,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = AppRoute.Dashboard
                    ) {
                        composable<AppRoute.Welcome> {
                            WelcomeScreen(
                                onConnectClick = {
                                    viewModel.markWelcomeCompleted()
                                    navController.navigate(AppRoute.ConnectDevices) {
                                        popUpTo<AppRoute.Welcome> { inclusive = true }
                                    }
                                },
                                onDashboardClick = {
                                    viewModel.markWelcomeCompleted()
                                    navController.navigate(AppRoute.Dashboard) {
                                        popUpTo<AppRoute.Welcome> { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable<AppRoute.Dashboard> {
                            DashboardScreen(
                                uiState = uiState,
                                onOpenConnect = { navigateTopLevel(AppRoute.ConnectDevices) },
                                onOpenQrScanner = { navController.navigate(AppRoute.QrScanner) },
                                onToggleStream = {
                                    ensureNotificationPermission()
                                    viewModel.toggleStreamPlayback()
                                },
                                onDisconnect = { viewModel.disconnect() },
                                onAndroidVolumeChange = viewModel::setAndroidVolume,
                                onLaptopVolumeChange = viewModel::setLaptopVolume,
                                onToggleAndroidMute = viewModel::toggleAndroidMute,
                                onToggleLaptopMute = viewModel::toggleLaptopMute,
                                onOpenSources = { navController.navigate(AppRoute.AudioSources) },
                                onOpenSettings = { navController.navigate(AppRoute.DeviceSettings) },
                                onOpenAbout = { navController.navigate(AppRoute.AboutApp) },
                                onOpenAiCoach = { navController.navigate(AppRoute.AiAudioCoach) }
                            )
                        }
                        composable<AppRoute.ConnectDevices> {
                            ConnectDevicesScreen(
                                uiState = uiState,
                                onStartDiscovery = viewModel::startDiscovery,
                                onStopDiscovery = viewModel::stopDiscovery,
                                onRefreshUsb = viewModel::refreshUsbBridge,
                                onSelectTransport = viewModel::setPreferredTransport,
                                onSelectDevice = viewModel::selectDiscoveredDevice,
                                onHostChange = viewModel::updateHostInput,
                                onPortChange = viewModel::updatePortInput,
                                onPairingCodeChange = viewModel::updatePairingCodeInput,
                                onOpenQrScanner = { navController.navigate(AppRoute.QrScanner) },
                                onConnectClick = {
                                    ensureNotificationPermission()
                                    viewModel.connectManual()
                                },
                                onDisconnectClick = viewModel::disconnect,
                                onToggleGroupHost = { enabled ->
                                    if (enabled) ensureNotificationPermission()
                                    viewModel.toggleGroupHost(enabled)
                                },
                                onRotateGroupHostCode = viewModel::rotateGroupHostCode,
                                onDisconnectGroupPeer = viewModel::disconnectGroupPeer,
                                onAcceptFastPairInvite = {
                                    ensureNotificationPermission()
                                    viewModel.acceptFastPairInvite()
                                },
                                onDismissFastPairInvite = viewModel::dismissFastPairInvite,
                                onAutoPairWifiChange = viewModel::setAutoPairWifi,
                                onAutoPairUsbChange = viewModel::setAutoPairUsb,
                                onAutoRunInternetChange = { enabled ->
                                    if (enabled) ensureNotificationPermission()
                                    viewModel.setAutoRunOnInternet(enabled)
                                },
                                onOneClickPairUsb = {
                                    ensureNotificationPermission()
                                    viewModel.oneClickPairUsb()
                                },
                                onConnectCloudDevice = { savedDevice ->
                                    ensureNotificationPermission()
                                    viewModel.connectSavedCloudDevice(savedDevice)
                                },
                                onToggleFavoriteCloudDevice = viewModel::toggleFavoriteCloudDevice,
                                onDeleteCloudDevice = viewModel::deleteSavedCloudDevice
                            )
                        }
                        composable<AppRoute.AudioStreaming> {
                            AudioStreamingScreen(
                                uiState = uiState,
                                onToggleStream = {
                                    ensureNotificationPermission()
                                    viewModel.toggleStreamPlayback()
                                },
                                onStopDisconnect = viewModel::disconnect,
                                onOpenConnect = { navigateTopLevel(AppRoute.ConnectDevices) }
                            )
                        }
                        composable<AppRoute.SyncSettings> {
                            SyncSettingsScreen(
                                uiState = uiState,
                                onUpdateSync = viewModel::updateSyncSettings,
                                onTriggerCalibrationPulse = viewModel::triggerCalibrationPulse
                            )
                        }
                        composable<AppRoute.VolumeControls> {
                            VolumeControlsScreen(
                                uiState = uiState,
                                onLaptopVolumeChange = viewModel::setLaptopVolume,
                                onAndroidVolumeChange = viewModel::setAndroidVolume,
                                onToggleLaptopMute = viewModel::toggleLaptopMute,
                                onToggleAndroidMute = viewModel::toggleAndroidMute,
                                onToggleLinkVolumes = viewModel::toggleLinkVolumes,
                                onResetVolumes = viewModel::resetVolumes
                            )
                        }
                        composable<AppRoute.AudioSources> {
                            AudioSourcesScreen(
                                uiState = uiState,
                                onUpdateSources = viewModel::updateAudioSources,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable<AppRoute.DeviceSettings> {
                            DeviceSettingsScreen(
                                uiState = uiState,
                                onSelectTransport = viewModel::setPreferredTransport,
                                onAutoReconnectChange = viewModel::setAutoReconnect,
                                onAutoPairWifiChange = viewModel::setAutoPairWifi,
                                onAutoPairUsbChange = viewModel::setAutoPairUsb,
                                onAutoRunInternetChange = { enabled ->
                                    if (enabled) ensureNotificationPermission()
                                    viewModel.setAutoRunOnInternet(enabled)
                                },
                                onKeepAwakeChange = viewModel::setKeepScreenAwake,
                                onBatterySaverChange = viewModel::setBatterySaverAudio,
                                onForgetPairedDevice = viewModel::forgetLastPairedDevice,
                                onClearCloudError = viewModel::clearCloudError,
                                onSignOut = {
                                    signOutFromFirebase(
                                        credentialManager = credentialManager,
                                        scope = authScope,
                                        onBeforeSignOut = { viewModel.prepareForSignOut() }
                                    )
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable<AppRoute.AboutApp> {
                            AboutAppScreen(
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable<AppRoute.QrScanner> {
                            QrScannerScreen(
                                onQrPaired = { raw ->
                                    ensureNotificationPermission()
                                    viewModel.handleScannedQr(raw)
                                },
                                onPairingComplete = {
                                    navigateTopLevel(AppRoute.Dashboard)
                                },
                                onManualEntryClick = {
                                    navController.popBackStack()
                                    navigateTopLevel(AppRoute.ConnectDevices)
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable<AppRoute.AiAudioCoach> {
                            val aiViewModel: AiAudioCoachViewModel = viewModel(
                                key = "ai_coach_${user.uid}"
                            )
                            val coachUiState by aiViewModel.uiState.collectAsStateWithLifecycle()
                            AiAudioCoachScreen(
                                mainUiState = uiState,
                                coachUiState = coachUiState,
                                onAnalyzeTelemetry = { aiViewModel.analyzeLiveAudio(uiState) },
                                onApplySyncSettings = { suggested ->
                                    viewModel.updateSyncSettings(suggested)
                                    aiViewModel.markTuningApplied()
                                },
                                onInputDraftChange = aiViewModel::updateInputDraft,
                                onSendMessage = { preset -> aiViewModel.sendMessage(uiState, preset) },
                                onClearChat = aiViewModel::clearChat,
                                onClearChatError = aiViewModel::clearChatError,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
