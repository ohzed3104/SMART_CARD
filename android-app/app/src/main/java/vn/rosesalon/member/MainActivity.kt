package vn.rosesalon.member

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.rosesalon.member.data.CustomerDashboard
import vn.rosesalon.member.data.CustomerSession
import vn.rosesalon.member.data.SalonApi
import vn.rosesalon.member.data.SessionStore
import vn.rosesalon.member.theme.*
import vn.rosesalon.member.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RoseSalonTheme {
                RoseMemberApp()
            }
        }
    }
}

@Composable
private fun RoseMemberApp() {
    val context = LocalContext.current
    val store = remember { SessionStore(context) }
    val api = remember {
        SalonApi(store.loadBaseUrl()).apply {
            token = store.loadSession()?.token
        }
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var session by remember { mutableStateOf(store.loadSession()) }
    var dashboard by remember { mutableStateOf<CustomerDashboard?>(null) }
    var currentTab by remember { mutableIntStateOf(0) }
    var preselectedBookingServices by remember { mutableStateOf<List<Int>?>(null) }
    var initialWalletSubTab by remember { mutableIntStateOf(0) }
    var photoVersion by remember { mutableIntStateOf(0) }

    suspend fun loadDashboard(silent: Boolean = false) {
        try {
            dashboard = api.dashboard()
        } catch (e: Exception) {
            val msg = e.message ?: "Không tải được dữ liệu thẻ"
            if (msg.contains("401") || msg.contains("đăng nhập", ignoreCase = true)) {
                store.saveSession(null)
                api.token = null
                session = null
                dashboard = null
            } else if (!silent) {
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    LaunchedEffect(session?.token) {
        if (session != null) {
            api.token = session?.token
            loadDashboard()
            while (true) {
                delay(5000)
                loadDashboard(silent = true)
            }
        }
    }

    LaunchedEffect(currentTab) {
        if (session != null && dashboard != null) {
            loadDashboard(silent = true)
        }
    }

    if (session == null) {
        AuthScreen(
            api = api,
            store = store,
            onAuthenticated = { next ->
                store.saveSession(next)
                api.token = next.token
                session = next
                currentTab = 0
            }
        )
        return
    }

    LiquidGlassBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = 86.dp)
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val data = dashboard
                if (data == null) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = RosePrimary)
                        Text("Đang đồng bộ thẻ thành viên…", fontSize = 13.sp, color = RoseTextSub)
                    }
                } else {
                    when (currentTab) {
                        0 -> HomeScreen(
                            dashboard = data,
                            photoUrl = if (data.card.hasPhoto) api.photoUrl(data.card.cardId, photoVersion) else null,
                            onNavigateTab = { tab ->
                                if (tab == 2) initialWalletSubTab = 0
                                currentTab = tab
                            },
                            onOpenRewards = {
                                initialWalletSubTab = 1
                                currentTab = 2
                            },
                            onOpenHistory = {
                                initialWalletSubTab = 2
                                currentTab = 2
                            },
                            onQuickBookCombo = { ids ->
                                preselectedBookingServices = ids
                                currentTab = 1
                            },
                            onRefresh = { scope.launch { loadDashboard() } }
                        )
                        1 -> BookingScreen(
                            api = api,
                            dashboard = data,
                            preselectedIds = preselectedBookingServices,
                            onConsumePreselected = { preselectedBookingServices = null },
                            onRefresh = { loadDashboard() },
                            onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                        )
                        2 -> WalletScreen(
                            api = api,
                            dashboard = data,
                            initialSubTab = initialWalletSubTab,
                            onRefresh = { loadDashboard() },
                            onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                        )
                        3 -> ProfileScreen(
                            api = api,
                            dashboard = data,
                            photoUrl = if (data.card.hasPhoto) api.photoUrl(data.card.cardId, photoVersion) else null,
                            onPhotoUpdated = { photoVersion++ },
                            onRefresh = { loadDashboard() },
                            onLogout = {
                                scope.launch {
                                    api.logout()
                                    store.saveSession(null)
                                    dashboard = null
                                    session = null
                                }
                            },
                            onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                        )
                    }
                }

                // Floating Liquid Glass Pill Bottom Navigation Bar
                FloatingGlassNavBar(
                    currentTab = currentTab,
                    onSelectTab = { idx ->
                        if (idx == 2) initialWalletSubTab = 0
                        currentTab = idx
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun FloatingGlassNavBar(
    currentTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        Triple(0, "Trang chủ", Icons.Rounded.Home),
        Triple(1, "Đặt lịch", Icons.Rounded.CalendarMonth),
        Triple(2, "Ví & Quà", Icons.Rounded.AccountBalanceWallet),
        Triple(3, "Tài khoản", Icons.Rounded.Person)
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = Color(0xF5FFFFFF),
        border = BorderStroke(1.dp, RoseBorder.copy(alpha = 0.85f)),
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (idx, label, icon) ->
                val selected = currentTab == idx
                NavPillItem(
                    label = label,
                    icon = icon,
                    selected = selected,
                    onClick = { onSelectTab(idx) }
                )
            }
        }
    }
}

@Composable
private fun NavPillItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) RoseSoft else Color.Transparent
    val tint = if (selected) RosePrimary else RoseTextSub
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            label,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = tint
        )
    }
}
