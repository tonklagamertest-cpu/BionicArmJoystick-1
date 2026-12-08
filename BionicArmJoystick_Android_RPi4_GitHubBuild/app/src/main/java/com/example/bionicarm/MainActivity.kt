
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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

private val SPP_UUID: UUID =
    UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

class MainActivity : ComponentActivity() {

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        BluetoothAdapter.getDefaultAdapter()
    }

    private var bluetoothSocket: BluetoothSocket? = null

    private var status by mutableStateOf("ยังไม่เชื่อมต่อ")
    private var devices by mutableStateOf(listOf<BluetoothDevice>())
    private var selectedDevice by mutableStateOf<BluetoothDevice?>(null)

    // ขอสิทธิ์ Bluetooth
    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { result ->
            if (result.values.all { it }) {
                loadPairedDevices()
            } else {
                status = "กรุณาอนุญาต Bluetooth Scan และ Connect"
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            TwoPoseScreen(
                status = status,
                devices = devices,
                selectedDevice = selectedDevice,
                onRefresh = {
                    requestBluetoothPermission()
                },
                onSelect = {
                    selectedDevice = it
                },
                onConnect = {
                    connectBluetooth()
                },
                onDisconnect = {
                    disconnectBluetooth()
                },
                onPose = {
                    sendPose(it)
                }
            )
        }

        requestBluetoothPermission()
    }

    // ขอสิทธิ์ตาม Android เวอร์ชัน
    private fun requestBluetoothPermission() {

        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH
            )
        }

        permissionLauncher.launch(permissions)
    }

    // ตรวจสอบอุปกรณ์ที่ Pair แล้ว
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

            if (
                selectedDevice == null ||
                devices.none {
                    it.address == selectedDevice?.address
                }
            ) {
                selectedDevice = devices.firstOrNull()
            }

            status = if (devices.isEmpty()) {
                "ยังไม่มีอุปกรณ์ Pair กรุณา Pair กับ Raspberry Pi ก่อน"
            } else {
                "พบอุปกรณ์ที่ Pair แล้ว ${devices.size} เครื่อง"
            }

        } catch (e: Exception) {
            status = "Bluetooth Error: ${e.message}"
        }
    }

    // เชื่อมต่อ Raspberry Pi ผ่าน Bluetooth Classic SPP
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

                val name = try {
                    device.name ?: device.address
                } catch (_: Exception) {
                    device.address
                }

                runOnUiThread {
                    status = "เชื่อมต่อสำเร็จ: $name"
                }

                // ไม่ส่งคำสั่งให้เซอร์โวขยับอัตโนมัติ

            } catch (e: Exception) {

                try {
                    newSocket?.close()
                } catch (_: Exception) {
                }

                bluetoothSocket = null

                runOnUiThread {
                    status = "เชื่อมต่อไม่สำเร็จ: ${e.message}"
                }
            }

        }.start()
    }

    // ส่งคำสั่งควบคุมเซอร์โวแยกกัน
    private fun sendPose(pose: String) {

        val socket = bluetoothSocket

        if (socket == null || !socket.isConnected) {
            status = "ยังไม่เชื่อมต่อ Bluetooth กรุณาเชื่อมต่อ Raspberry Pi ก่อน"
            return
        }

        // อนุญาตเฉพาะ UPPER และ LOWER
        if (pose != "UPPER" && pose != "LOWER") return

        Thread {

            try {
                synchronized(socket) {

                    socket.outputStream.write(
                        "P:$pose\n".toByteArray(Charsets.UTF_8)
                    )

                    socket.outputStream.flush()
                }

                runOnUiThread {
                    status = if (pose == "UPPER") {
                        "ส่งคำสั่ง UPPER แล้ว"
                    } else {
                        "ส่งคำสั่ง LOWER แล้ว"
                    }
                }

            } catch (e: Exception) {

                runOnUiThread {
                    status = "Bluetooth หลุด: ${e.message}"
                    disconnectBluetooth()
                }
            }

        }.start()
    }

    // ตัดการเชื่อมต่อ
    private fun disconnectBluetooth() {

        try {
            bluetoothSocket?.close()
        } catch (_: Exception) {
        }

        bluetoothSocket = null
        status = "ตัดการเชื่อมต่อแล้ว"
    }

    override fun onDestroy() {
        disconnectBluetooth()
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
    onPose: (String) -> Unit
) {

    val connected =
        status.startsWith("เชื่อมต่อสำเร็จ") ||
        status.startsWith("ส่งคำสั่ง")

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

            // หัวข้อแอป
            Column {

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
            }

            // กล่อง Bluetooth
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = panel
                ),
                shape = RoundedCornerShape(18.dp)
            ) {

                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Surface(
                            modifier = Modifier.size(10.dp),
                            shape = RoundedCornerShape(50),
                            color = if (connected) {
                                Color(0xFF22C55E)
                            } else {
                                Color(0xFFF59E0B)
                            }
                        ) {}

                        Spacer(Modifier.width(9.dp))

                        Column(Modifier.weight(1f)) {

                            Text(
                                if (connected) {
                                    "BLUETOOTH CONNECTED"
                                } else {
                                    "BLUETOOTH DISCONNECTED"
                                },
                                color = if (connected) {
                                    Color(0xFF86EFAC)
                                } else {
                                    Color(0xFFFCD34D)
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )

                            Text(
                                status,
                                color = muted,
                                fontSize = 11.sp
                            )
                        }
                    }

                    if (devices.isNotEmpty()) {

                        Text(
                            "เลือก Raspberry Pi ที่ Pair ไว้",
                            color = muted,
                            fontSize = 12.sp
                        )

                        devices.forEach { device ->

                            val deviceName = try {
                                device.name ?: "Bluetooth device"
                            } catch (_: Exception) {
                                "Bluetooth device"
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {

                                RadioButton(
                                    selected =
                                        selectedDevice?.address ==
                                        device.address,
                                    onClick = {
                                        onSelect(device)
                                    }
                                )

                                Text(
                                    "$deviceName (${device.address})",
                                    color = Color.White,
                                    fontSize = 11.sp
                                )
                            }
                        }

                    } else {

                        Text(
                            "ยังไม่พบอุปกรณ์ที่ Pair ไว้ ให้ Pair มือถือกับ Raspberry Pi ใน Settings > Bluetooth ก่อน",
                            color = muted,
                            fontSize = 11.sp
                        )
                    }

                    // ปุ่ม Bluetooth
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(8.dp)
                    ) {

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
                "แตะปุ่มที่ต้องการ แต่ละปุ่มควบคุมเซอร์โวเพียงตัวเดียว",
                color = muted,
                fontSize = 12.sp
            )

            // UPPER: เซอร์โวตัวบน CH0
            PoseCard(
                emoji = "☝️",
                title = "UPPER",
                subtitle = "ควบคุมเซอร์โวตัวบน CH0",
                hint = "แตะเพื่อขยับตัวบนเท่านั้น",
                accent = Color(0xFF0E7490),
                onClick = {
                    onPose("UPPER")
                }
            )

            // LOWER: เซอร์โวตัวล่าง CH1
            PoseCard(
                emoji = "✋",
                title = "LOWER",
                subtitle = "ควบคุมเซอร์โวตัวล่าง CH1",
                hint = "แตะเพื่อขยับตัวล่างเท่านั้น",
                accent = Color(0xFF166534),
                onClick = {
                    onPose("LOWER")
                }
            )

            Text(
                "คำสั่ง Bluetooth: P:UPPER และ P:LOWER • Bluetooth Classic SPP",
                color = muted,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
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
    onClick: () -> Unit
) {

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = accent
        ),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 5.dp
        )
    ) {

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Text(
                emoji,
                fontSize = 66.sp
            )

            Spacer(Modifier.width(18.dp))

            Column(
                Modifier.weight(1f),
                verticalArrangement =
                    Arrangement.spacedBy(5.dp)
            ) {

                Text(
                    title,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold
                )

                Text(
                    subtitle,
                    color = Color.White,
                    fontSize = 13.sp
                )

                Text(
                    hint,
                    color = Color(0xFFE0F2FE),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                "›",
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Light
            )
        }
    }
}
