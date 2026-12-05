package vn.rosesalon.member.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.rosesalon.member.data.CustomerSession
import vn.rosesalon.member.data.SalonApi
import vn.rosesalon.member.theme.*

@Composable
fun AuthScreen(
    api: SalonApi,
    onAuthenticated: (CustomerSession) -> Unit
) {
    val scope = rememberCoroutineScope()
    var isRegister by remember { mutableStateOf(false) }
    var fullName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("0901234567") }
    var password by remember { mutableStateOf("123456") }
    var serverUrl by remember { mutableStateOf(api.baseUrl) }
    var showServerConfig by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RoseBg)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))

        // Luxury Pink Brand Header
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(RosePrimary, Color(0xFFF06595)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        }

        Spacer(Modifier.height(14.dp))
        Text("Rosé Hair Salon", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = RoseText)
        Text("Ứng dụng Thành viên & Đặt lịch", fontSize = 14.sp, color = RoseTextSub)

        Spacer(Modifier.height(28.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = RoseSurface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Mode switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(RoseSoft)
                        .padding(4.dp)
                ) {
                    val modes = listOf(false to "Đăng nhập", true to "Đăng ký mới")
                    modes.forEach { (reg, label) ->
                        val active = isRegister == reg
                        Button(
                            onClick = {
                                isRegister = reg
                                error = ""
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(9.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (active) RoseSurface else Color.Transparent,
                                contentColor = if (active) RosePrimary else RoseTextSub
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp)
                        ) {
                            Text(label, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (isRegister) {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it; error = "" },
                        label = { Text("Họ và tên") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it; error = "" },
                    label = { Text("Số điện thoại") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; error = "" },
                    label = { Text("Mật khẩu") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                if (error.isNotEmpty()) {
                    Text(error, color = RoseDanger, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                Button(
                    onClick = {
                        scope.launch {
                            loading = true
                            error = ""
                            api.baseUrl = serverUrl.trim().trimEnd('/')
                            try {
                                val session = if (isRegister) {
                                    api.register(phone.trim(), password, fullName.trim())
                                } else {
                                    api.login(phone.trim(), password)
                                }
                                api.token = session.token
                                onAuthenticated(session)
                            } catch (e: Exception) {
                                error = e.message ?: "Không thể đăng nhập"
                            } finally {
                                loading = false
                            }
                        }
                    },
                    enabled = !loading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text(if (isRegister) "Tạo tài khoản & Mở thẻ thành viên" else "Đăng nhập", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        TextButton(onClick = { showServerConfig = !showServerConfig }) {
            Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (showServerConfig) "Ẩn cấu hình máy chủ" else "Cấu hình địa chỉ máy chủ (Emulator / Wi-Fi)")
        }

        if (showServerConfig) {
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("Địa chỉ API Backend") },
                supportingText = { Text("Emulator: http://10.0.2.2:8081 · Điện thoại thật: http://<IP-PC>:8081") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        }
    }
}
