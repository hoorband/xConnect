// app/src/main/java/com/example/MainActivity.kt
package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.AppThemeMode
import com.example.ui.HopViewModel
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.ConfigsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.HopTunnelTheme
import com.example.vpn.HopVpnService
import com.example.vpn.TunnelStatus
import com.example.vpn.VpnStateHolder
import kotlinx.coroutines.launch

private const val ROUTE_TUNNEL = "tunnel"
private const val ROUTE_CONFIGS = "configs"
private const val ROUTE_SETTINGS = "settings"

private data class NavDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val testTag: String,
)

class MainActivity : ComponentActivity() {
    private var notificationPermissionTrigger by mutableLongStateOf(0L)
    private var vpnPermissionRequestConfigId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntentExtras(intent)

        lifecycleScope.launch {
            VpnStateHolder.exitEvents.collect {
                finishAndRemoveTask()
            }
        }

        setContent {
            val viewModel: HopViewModel = viewModel()
            HopTunnelApp(
                viewModel = viewModel,
                vpnPermissionRequestConfigId = vpnPermissionRequestConfigId,
                onConsumedVpnPermissionRequest = { vpnPermissionRequestConfigId = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentExtras(intent)
    }

    private fun handleIntentExtras(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_REQUEST_VPN_PERMISSION, false) == true) {
            val cfgId = intent.getLongExtra(HopVpnService.EXTRA_CONFIG_ID, -1L)
            vpnPermissionRequestConfigId = cfgId
            intent.removeExtra(EXTRA_REQUEST_VPN_PERMISSION)
        }
        notificationPermissionTrigger = System.currentTimeMillis()
    }

    companion object {
        const val EXTRA_REQUEST_VPN_PERMISSION = "extra_request_vpn_permission"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HopTunnelApp(
    viewModel: HopViewModel,
    vpnPermissionRequestConfigId: Long? = null,
    onConsumedVpnPermissionRequest: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = stringsFor(uiState.preferences.language)
    val darkTheme = uiState.preferences.themeMode == AppThemeMode.DARK

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_TUNNEL

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var pendingConfigIdToConnect by remember { mutableStateOf<Long?>(null) }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val configId = pendingConfigIdToConnect
        pendingConfigIdToConnect = null
        if (result.resultCode == Activity.RESULT_OK && configId != null && configId > 0L) {
            viewModel.startVpn(configId)
        } else if (result.resultCode != Activity.RESULT_OK) {
            scope.launch { snackbarHostState.showSnackbar(strings.vpnPermissionDenied) }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.ensureStandbyServiceRunning()
        }
        val configId = pendingConfigIdToConnect ?: return@rememberLauncherForActivityResult
        val prepareIntent = viewModel.prepareVpnIntent()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            pendingConfigIdToConnect = null
            viewModel.startVpn(configId)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                viewModel.ensureStandbyServiceRunning()
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            viewModel.ensureStandbyServiceRunning()
        }
    }

    LaunchedEffect(vpnPermissionRequestConfigId) {
        val cfgId = vpnPermissionRequestConfigId ?: return@LaunchedEffect
        onConsumedVpnPermissionRequest()
        val targetId = if (cfgId > 0L) cfgId else uiState.activeConfig?.id
        val prepareIntent = viewModel.prepareVpnIntent()
        if (prepareIntent != null) {
            pendingConfigIdToConnect = targetId
            vpnPermissionLauncher.launch(prepareIntent)
        } else if (targetId != null && targetId > 0L) {
            viewModel.startVpn(targetId)
        }
    }

    fun requestVpnConnect(configId: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingConfigIdToConnect = configId
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        val prepareIntent = viewModel.prepareVpnIntent()
        if (prepareIntent != null) {
            pendingConfigIdToConnect = configId
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpn(configId)
        }
    }

    val destinations = listOf(
        NavDestination(
            route = ROUTE_TUNNEL,
            label = strings.navTunnel,
            icon = Icons.Outlined.Shield,
            testTag = "nav_tunnel",
        ),
        NavDestination(
            route = ROUTE_CONFIGS,
            label = strings.navConfigs,
            icon = Icons.Outlined.Hub,
            testTag = "nav_configs",
        ),
        NavDestination(
            route = ROUTE_SETTINGS,
            label = strings.navSettings,
            icon = Icons.Outlined.Settings,
            testTag = "nav_settings",
        ),
    )

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(ROUTE_TUNNEL) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    HopTunnelTheme(
        darkTheme = darkTheme,
        language = uiState.preferences.language,
        accent = uiState.preferences.accent,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    Column {
                        CenterAlignedTopAppBar(
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_xconnect_logo),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = strings.appTitle,
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                            ),
                        )
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                    }
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        Column {
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp,
                            ) {
                                destinations.forEach { dest ->
                                    val selected = currentRoute == dest.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTo(dest.route) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            indicatorColor = Color.Transparent,
                                        ),
                                        icon = {
                                            Icon(
                                                imageVector = dest.icon,
                                                contentDescription = dest.label,
                                            )
                                        },
                                        label = { Text(dest.label) },
                                        modifier = Modifier.testTag(dest.testTag),
                                    )
                                }
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight(),
                        ) {
                            destinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        indicatorColor = Color.Transparent,
                                    ),
                                    icon = {
                                        Icon(
                                            imageVector = dest.icon,
                                            contentDescription = dest.label,
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    modifier = Modifier.testTag(dest.testTag),
                                )
                            }
                        }
                        VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                    }

                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_TUNNEL,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        composable(ROUTE_TUNNEL) {
                            HomeScreen(
                                uiState = uiState,
                                strings = strings,
                                onToggleConnection = { config ->
                                    when (uiState.telemetry.status) {
                                        TunnelStatus.CONNECTED, TunnelStatus.CONNECTING -> viewModel.stopVpn()
                                        else -> requestVpnConnect(config.id)
                                    }
                                },
                                onSelectConfig = viewModel::selectConfig,
                                onNavigateToConfigs = { navigateTo(ROUTE_CONFIGS) },
                                onPingGoogle = viewModel::pingGoogle,
                            )
                        }

                        composable(ROUTE_CONFIGS) {
                            ConfigsScreen(
                                uiState = uiState,
                                strings = strings,
                                onSelectConfig = viewModel::selectConfig,
                                onSaveConfig = viewModel::saveConfig,
                                onDeleteConfig = viewModel::deleteConfig,
                            )
                        }

                        composable(ROUTE_SETTINGS) {
                            SettingsScreen(
                                uiState = uiState,
                                strings = strings,
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetAccent = viewModel::setAccent,
                                onSetLanguage = viewModel::setLanguage,
                                onClearLogs = viewModel::clearLogs,
                            )
                        }
                    }
                }
            }
        }
    }
}
