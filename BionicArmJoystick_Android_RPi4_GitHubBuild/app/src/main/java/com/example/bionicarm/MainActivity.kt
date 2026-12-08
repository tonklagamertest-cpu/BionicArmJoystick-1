
package com.example.bionicarm

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID
import java.util.concurrent.Executors

private val SPP_UUID =
    UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

class MainActivity : ComponentActivity() {

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        BluetoothAdapter.getDefaultAdapter()
    }

    @Volatile
    private var bluetoothSocket: BluetoothSocket? = null

    private val sendExecutor = Executors.newSingleThreadExecutor()

    private var status by mutableStateOf("ยังไม่เชื่อมต่อ")
    private var devices by mutableStateOf(listOf<BluetoothDevice>())
    private var selectedDevice by mutableStateOf<BluetoothDevice?>(null)

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { result ->
            if (result.values.all { it }) {
                loadPairedDevices()
            } else {
                status = "กรุณาอนุญาต Bluetooth"
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            TwoPoseScreen(
                status = status,
                devices = devices,
                selectedDevice = selectedDevice,
                onRefresh = { requestBluetoothPermission() },
                onSelect = { selectedDevice = it },
                onConnect = { connectBluetooth() },
                onDisconnect = { disconnectBluetooth() },
                onServoPress = { sendServoCommand(it, true) },
                onServoRelease = { sendServoCommand(it, false) }
            )
        }

        requestBluetoothPermission()
    }

    private fun requestBluetoothPermission() {
        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN
            )
        } else {
            arrayOf(Manifest.permission.BLUETOOTH)
        }

        permissionLauncher.launch(permissions)
    }

    @Suppress("MissingPermission")
    private fun loadPairedDevices() {
        try {
            val adapter = bluetoothAdapter

            if (adapter == null) {
                status = "โทรศัพท์ไม่รองรับ Bluetooth"
                return
            }

            devices = adapter.bondedDevices
                .toList()
                .sortedBy { it.name ?: it.address }

            if (selectedDevice == null ||
                devices.none { it.address == selectedDevice?.address }) {
                selectedDevice = devices.firstOrNull()
            }

            status = if (devices.isEmpty()) {
                "ยังไม่มีอุปกรณ์ Pair"
            } else {
                "พบอุปกรณ์ที่ Pair แล้ว ${devices.size} เครื่อง"
            }

        } catch (e: Exception) {
            status = "Bluetooth Error: ${e.message}"
        }
    }

    @Suppress("MissingPermission")
    private fun connectBluetooth() {
        val device = selectedDevice

        if (device == null) {
            status = "กรุณาเลือก Raspberry Pi"
            return
        }

        Thread {
            var newSocket: BluetoothSocket? = null

            try {
                bluetoothSocket?.close()
                bluetoothSocket = null

                bluetoothAdapter?.cancelDiscovery()

                newSocket =
                    device.createRfcommSocketToServiceRecord(SPP_UUID)

                runOnUiThread {
                    status = "กำลังเชื่อมต่อ..."
                }

                newSocket.connect()
                bluetoothSocket = newSocket

                runOnUiThread {
                    status = "เชื่อมต่อสำเร็จ: ${device.name ?: device.address}"
                }

            } catch (e: Exception) {
                try {
                    newSocket?.close()
                } catch (_: Exception) {}

                bluetoothSocket = null

                runOnUiThread {
                    status = "เชื่อมต่อไม่สำเร็จ: ${e.message}"
                }
            }
        }.start()
    }

    // กด = DOWN, ปล่อย = UP
    private fun sendServoCommand(servo: String, pressed: Boolean) {

        if (servo != "UPPER" && servo != "LOWER") return

        val command = if (pressed) {
            "P:$servo:DOWN\n"
        } else {
            "P:$servo:UP\n"
        }

        sendExecutor.execute {
            try {
                val socket = bluetoothSocket

                if (socket == null || !socket.isConnected) {
                    runOnUiThread {
                        status = "ยังไม่ได้เชื่อมต่อ Bluetooth"
                    }
                    return@execute
                }

                synchronized(socket) {
                    socket.outputStream.write(
                        command.toByteArray(Charsets.UTF_8)
                    )
                    socket.outputStream.flush()
                }

                runOnUiThread {
                    status = if (pressed) {
                        "$servo กำลังขยับ"
                    } else {
                        "$servo กลับตำแหน่ง HOME"
                    }
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status = "Bluetooth หลุด: ${e.message}"
                    disconnectBluetooth()
                }
            }
        }
    }

    private fun disconnectBluetooth() {
        try {
            bluetoothSocket?.close()
        } catch (_: Exception) {}

        bluetoothSocket = null
        status = "ตัดการเชื่อมต่อแล้ว"
    }

    override fun onDestroy() {
        disconnectBluetooth()
        sendExecutor.shutdownNow()
        super.onDestroy()
    }
}

@Composable
private fun TwoPoseScreen(
    status: String,
    devices: List<BluetoothDevice>,
    selectedDevice: BluetoothDevice?,
    onRefresh: () -> Unit,
    onSelect: (BluetoothDevice) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onServoPress: (String) -> Unit,
    onServoRelease: (String) -> Unit
) {
    val connected =
        status.startsWith("เชื่อมต่อสำเร็จ") ||
        status.contains("กำลังขยับ") ||
        status.contains("กลับตำแหน่ง HOME")

    val bg = Color(0xFF0A1220)
    val panel = Color(0xFF17263B)
    val muted = Color(0xFF9FB0C7)

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF38BDF8),
            background = bg,
            surface = panel,
            onSurface = Color.White
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {

            Text(
                "BIONIC HAND",
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(
                "INDEPENDENT SERVO CONTROL • RASPBERRY PI 4",
                color = muted,
                fontSize = 10.sp
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = panel)
            ) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        if (connected) "BLUETOOTH CONNECTED"
                        else "BLUETOOTH DISCONNECTED",
                        color = if (connected) Color(0xFF86EFAC)
                        else Color(0xFFFCD34D),
                        fontWeight = FontWeight.Bold
                    )

                    Text(status, color = muted, fontSize = 12.sp)

                    devices.forEach { device ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = selectedDevice?.address == device.address,
                                onClick = { onSelect(device) }
                            )

                            Text(
                                "${device.name ?: "Bluetooth"} (${device.address})",
                                color = Color.White,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onRefresh,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("รีเฟรช")
                        }

                        Button(
                            onClick = onConnect,
                            modifier = Modifier.weight(1f),
                            enabled = !connected
                        ) {
                            Text("เชื่อมต่อ")
                        }

                        OutlinedButton(
                            onClick = onDisconnect,
                            enabled = connected
                        ) {
                            Text("ตัด")
                        }
                    }
                }
            }

            Text(
                "ควบคุมเซอร์โวแยกกัน",
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "กดค้างเพื่อขยับ • ปล่อยเพื่อกลับ HOME",
                color = muted,
                fontSize = 12.sp
            )

            PoseCard(
                emoji = "☝️",
                title = "UPPER",
                subtitle = "เซอร์โวตัวบน CH0",
                hint = "กดค้างเพื่อขยับ • ปล่อยเพื่อกลับ",
                accent = Color(0xFF0E7490),
                onPress = { onServoPress("UPPER") },
                onRelease = { onServoRelease("UPPER") }
            )

            PoseCard(
                emoji = "✋",
                title = "LOWER",
                subtitle = "เซอร์โวตัวล่าง CH1",
                hint = "กดค้างเพื่อขยับ • ปล่อยเพื่อกลับ",
                accent = Color(0xFF166534),
                onPress = { onServoPress("LOWER") },
                onRelease = { onServoRelease("LOWER") }
            )

            Text(
                "HOME = 1500 µs • UPPER = 1550 µs • LOWER = 1650 µs",
                color = muted,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PoseCard(
    emoji: String,
    title: String,
    subtitle: String,
    hint: String,
    accent: Color,
    onPress: () -> Unit,
    onRelease: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .pointerInput(onPress, onRelease) {
                detectTapGestures(
                    onPress = {
                        onPress()
                        tryAwaitRelease()
                        onRelease()
                    }
                )
            },
        colors = CardDefaults.cardColors(containerColor = accent),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(emoji, fontSize = 66.sp)

            Spacer(Modifier.width(18.dp))

            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    title,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold
                )

                Text(subtitle, color = Color.White, fontSize = 13.sp)
                Text(hint, color = Color(0xFFE0F2FE), fontSize = 11.sp)
            }

            Text("›", color = Color.White, fontSize = 34.sp)
        }
    }
}
