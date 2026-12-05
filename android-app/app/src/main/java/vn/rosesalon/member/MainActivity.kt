package vn.rosesalon.member

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import vn.rosesalon.member.data.CustomerDashboard
import vn.rosesalon.member.data.CustomerSession
import vn.rosesalon.member.data.SalonApi
import vn.rosesalon.member.theme.RosePrimary
import vn.rosesalon.member.theme.RoseSalonTheme
import vn.rosesalon.member.theme.RoseSurface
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
    val api = remember { SalonApi("http://10.0.2.2:8081") }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var session by remember { mutableStateOf<CustomerSession?>(null) }
    var dashboard by remember { mutableStateOf<CustomerDashboard?>(null) }
    var currentTab by remember { mutableIntStateOf(0) }

    suspend fun loadDashboard() {
        try {
            dashboard = api.dashboard()
        } catch (e: Exception) {
            snackbarHostState.showSnackbar(e.message ?: "Không tải được dữ liệu thẻ")
        }
    }

    LaunchedEffect(session) {
        if (session != null) {
            loadDashboard()
        }
    }

    if (session == null) {
        AuthScreen(api = api, onAuthenticated = { next ->
            session = next
            currentTab = 0
        })
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = RoseSurface) {
                val items = listOf(
                    Triple(0, "Trang chủ", Icons.Rounded.Home),
                    Triple(1, "Đặt lịch", Icons.Rounded.CalendarMonth),
                    Triple(2, "Ví & Nạp", Icons.Rounded.AccountBalanceWallet),
                    Triple(3, "Tài khoản", Icons.Rounded.Person)
                )
                items.forEach { (idx, label, icon) ->
                    NavigationBarItem(
                        selected = currentTab == idx,
                        onClick = { currentTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = RosePrimary,
                            selectedTextColor = RosePrimary
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val data = dashboard
            if (data == null) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = RosePrimary)
            } else {
                when (currentTab) {
                    0 -> HomeScreen(
                        dashboard = data,
                        photoUrl = if (data.card.hasPhoto) api.photoUrl(data.card.cardId) else null,
                        onNavigateTab = { currentTab = it },
                        onRefresh = { scope.launch { loadDashboard() } }
                    )
                    1 -> BookingScreen(
                        api = api,
                        dashboard = data,
                        onRefresh = { loadDashboard() },
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                    2 -> WalletScreen(
                        api = api,
                        dashboard = data,
                        onRefresh = { loadDashboard() },
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                    3 -> ProfileScreen(
                        api = api,
                        dashboard = data,
                        onRefresh = { loadDashboard() },
                        onLogout = {
                            scope.launch {
                                api.logout()
                                dashboard = null
                                session = null
                            }
                        },
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }
            }
        }
    }
}
