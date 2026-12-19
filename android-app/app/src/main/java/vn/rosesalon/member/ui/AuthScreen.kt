package vn.rosesalon.member.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.rosesalon.member.R
import vn.rosesalon.member.data.CustomerSession
import vn.rosesalon.member.data.SalonApi
import vn.rosesalon.member.data.SessionStore
import vn.rosesalon.member.theme.*

@Composable
fun AuthScreen(
    api: SalonApi,
    store: SessionStore,
    onAuthenticated: (CustomerSession) -> Unit
) {
    val scope = rememberCoroutineScope()
    var isRegister by remember { mutableStateOf(false) }
    var phone by remember { mutableStateOf("0901234567") }
    var password by remember { mutableStateOf("123456") }
    var fullName by remember { mutableStateOf("") }
    var branchCode by remember { mutableStateOf("RS01") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var serverUrlInput by remember { mutableStateOf(api.baseUrl) }

    val branches = listOf(
        "RS01" to "Hà Nội (CS1)",
        "RS02" to "TP.HCM (Q1)",
        "RS03" to "Đà Nẵng"
    )

    LiquidGlassBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    shape = CircleShape,
                    color = RoseGlass,
                    border = BorderStroke(1.dp, RoseBorder),
                    modifier = Modifier.clickable {
                        serverUrlInput = api.baseUrl
                        showServerDialog = true
                    }
                ) {
                    Icon(
                        Icons.Rounded.Settings,
                        contentDescription = "Cấu hình máy chủ",
                        tint = RoseTextSub,
                        modifier = Modifier.padding(10.dp).size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .size(92.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(RosePrimary, RoseCoral, RoseGold)))
                    .border(2.5.dp, Color.White, RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.salon_logo),
                    contentDescription = "Rosé Hair Salon",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(Modifier.height(14.dp))
            Text("Rosé Hair Salon", fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = RoseText)
            Text(
                "Thẻ thành viên thông minh & Đặt lịch làm đẹp",
                fontSize = 13.5.sp,
                color = RoseTextSub
            )

            Spacer(Modifier.height(22.dp))

            GlassCard(modifier = Modifier.fillMaxWidth(), radius = 26.dp) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Segmented Switcher
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(RoseSoft)
                            .padding(4.dp)
                    ) {
                        listOf(false to "Đăng nhập", true to "Mở thẻ mới").forEach { (reg, label) ->
                            val selected = isRegister == reg
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) RoseSurface else Color.Transparent)
                                    .clickable {
                                        isRegister = reg
                                        error = null
                                        if (reg) {
                                            phone = ""
                                            password = ""
                                        } else {
                                            phone = "0901234567"
                                            password = "123456"
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.5.sp,
                                    color = if (selected) RosePrimary else RoseTextSub
                                )
                            }
                        }
                    }

                    if (isRegister) {
                        OutlinedTextField(
                            value = fullName,
                            onValueChange = { fullName = it },
                            label = { Text("Họ và tên khách hàng") },
                            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null, tint = RosePrimary) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Storefront, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(16.dp))
                                Text("Chi nhánh cấp thẻ thành viên", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = RoseTextSub)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                branches.forEach { (code, label) ->
                                    FilterChip(
                                        selected = branchCode == code,
                                        onClick = { branchCode = code },
                                        label = { Text(label, fontSize = 11.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("Số điện thoại") },
                        leadingIcon = { Icon(Icons.Rounded.Phone, contentDescription = null, tint = RosePrimary) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Mật khẩu") },
                        leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = RosePrimary) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    if (error != null) {
                        Surface(
                            color = RoseDangerSoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFFFECACA)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = error!!,
                                color = RoseDanger,
                                fontSize = 12.5.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                loading = true
                                error = null
                                try {
                                    val session = if (isRegister) {
                                        api.register(phone.trim(), password, fullName.trim(), branchCode)
                                    } else {
                                        api.login(phone.trim(), password)
                                    }
                                    onAuthenticated(session)
                                } catch (e: Exception) {
                                    error = e.message ?: "Đăng nhập thất bại"
                                } finally {
                                    loading = false
                                }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RosePrimary)
                    ) {
                        if (loading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text(
                                if (isRegister) "Đăng ký & Cấp thẻ thành viên" else "Đăng nhập ngay",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }

                    if (!isRegister) {
                        Surface(
                            color = RoseSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Tài khoản mẫu: 0901234567 / 123456 (PIN thẻ: 654321)",
                                fontSize = 11.5.sp,
                                color = RoseTextSub,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showServerDialog) {
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            containerColor = RoseSurface,
            title = { Text("Cấu hình máy chủ Salon", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Máy ảo Emulator dùng 10.0.2.2:8081. Điện thoại thật cùng Wi-Fi nhập IP LAN của máy tính.",
                        fontSize = 12.5.sp,
                        color = RoseTextSub
                    )
                    OutlinedTextField(
                        value = serverUrlInput,
                        onValueChange = { serverUrlInput = it },
                        label = { Text("URL Backend API") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val clean = serverUrlInput.trim().trimEnd('/')
                    if (clean.startsWith("http")) {
                        api.baseUrl = clean
                        store.saveBaseUrl(clean)
                    }
                    showServerDialog = false
                }) { Text("Lưu cấu hình") }
            },
            dismissButton = {
                TextButton(onClick = {
                    serverUrlInput = "http://10.0.2.2:8081"
                }) { Text("Mặc định Emulator") }
            }
        )
    }
}
