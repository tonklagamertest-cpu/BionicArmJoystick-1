
package com.example.bionicarm

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID
import kotlin.math.sqrt
import kotlin.math.roundToInt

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
            MaterialTheme {
                JoystickScreen(
                    status = status,
                    devices = devices,
                    selectedDevice = selectedDevice,
                    onRefresh = { requestBluetoothPermission() },
                    onSelect = { selectedDevice = it },
                    onConnect = { connectBluetooth() },
                    onDisconnect = { disconnectBluetooth() },
                    onAngles = { sendAngles(it) }
                )
            }
        }

        requestBluetoothPermission()
    }

    private fun requestBluetoothPermission() {
        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.BLUETOOTH)
        }

        permissionLauncher.launch(permissions)
    }

    @Suppress("MissingPermission")
    private fun loadPairedDevices() {
        try {
            if (bluetoothAdapter == null) {
                status = "โทรศัพท์ไม่รองรับ Bluetooth"
                return
            }

            devices = bluetoothAdapter!!
                .bondedDevices
                .toList()
                .sortedBy { it.name ?: it.address }

            if (selectedDevice == null) {
                selectedDevice = devices.firstOrNull()
            }

            status = if (devices.isEmpty()) {
                "ยังไม่มีอุปกรณ์ Pair กับ Raspberry Pi ก่อน"
            } else {
                "พบอุปกรณ์ที่ Pair แล้ว ${devices.size} เครื่อง"
            }

        } catch (e: Exception) {
            status = "Bluetooth Error: ${e.message}"
        }
    }

    @Suppress("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice): String {
        return try {
            device.name ?: "Bluetooth Device"
        } catch (e: Exception) {
            "Bluetooth Device"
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
            try {
                bluetoothSocket?.close()

                val newSocket =
                    device.createRfcommSocketToServiceRecord(SPP_UUID)

                runOnUiThread {
                    status = "กำลังเชื่อมต่อ..."
                }

                newSocket.connect()
                bluetoothSocket = newSocket

                runOnUiThread {
                    status = "เชื่อมต่อสำเร็จ: ${safeDeviceName(device)}"
                }

                sendAngles(intArrayOf(90, 90, 90, 90))

            } catch (e: Exception) {

                try {
                    bluetoothSocket?.close()
                } catch (_: Exception) {
                }

                bluetoothSocket = null

                runOnUiThread {
                    status = "เชื่อมต่อไม่สำเร็จ: ${e.message}"
                }
            }
        }.start()
    }

    private fun sendAngles(angles: IntArray) {

        val socket = bluetoothSocket ?: return

        val safeAngles = angles.map { it.coerceIn(0, 180) }

        val message = "S:${safeAngles.joinToString(",")}\n"

        Thread {
            try {
                synchronized(socket) {
                    socket.outputStream.write(
                        message.toByteArray(Charsets.UTF_8)
                    )
                    socket.outputStream.flush()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status = "Bluetooth หลุด: ${e.message}"
                    disconnectBluetooth()
                }
            }
        }.start()
    }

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
private fun JoystickScreen(
    status: String,
    devices: List<BluetoothDevice>,
    selectedDevice: BluetoothDevice?,
    onRefresh: () -> Unit,
    onSelect: (BluetoothDevice) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onAngles: (IntArray) -> Unit
) {

    var base by remember { mutableIntStateOf(90) }
    var shoulder by remember { mutableIntStateOf(90) }
    var elbow by remember { mutableIntStateOf(90) }
    var grip by remember { mutableIntStateOf(90) }

    fun sendCurrentAngles() {
        onAngles(
            intArrayOf(base, shoulder, elbow, grip)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {

        Text(
            "BIONIC ARM",
            fontSize = 28.sp,
            color = Color(0xFF2563EB)
        )

        Text(
            "Bluetooth Joystick • Raspberry Pi 4",
            color = Color.Gray
        )

        Spacer(Modifier.height(16.dp))

        Text(
            "สถานะ: $status",
            style = MaterialTheme.typography.bodyMedium
        )

        Spacer(Modifier.height(12.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {

            Button(onClick = onRefresh) {
                Text("ค้นหาอุปกรณ์")
            }

            Spacer(Modifier.width(6.dp))

            Button(onClick = onConnect) {
                Text("เชื่อมต่อ")
            }

            Spacer(Modifier.width(6.dp))

            OutlinedButton(onClick = onDisconnect) {
                Text("ตัด")
            }
        }

        Spacer(Modifier.height(12.dp))

        Text("อุปกรณ์ Bluetooth ที่ Pair แล้ว")

        devices.forEach { device ->

            val deviceName = try {
                "${device.name ?: "Bluetooth"} (${device.address})"
            } catch (_: Exception) {
                "Bluetooth Device"
            }

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {

                RadioButton(
                    selected = selectedDevice == device,
                    onClick = { onSelect(device) }
                )

                Text(
                    deviceName,
                    fontSize = 12.sp
                )
            }
        }

        if (devices.isEmpty()) {
            Text(
                "กรุณา Pair Raspberry Pi ใน Settings > Bluetooth",
                color = Color.Red
            )
        }

        HorizontalDivider(
            Modifier.padding(vertical = 16.dp)
        )

        Text(
            "จอยซ้าย: ฐานและไหล่",
            style = MaterialTheme.typography.titleMedium
        )

        JoystickPad { x, y ->

            base = (90 + x * 90)
                .roundToInt()
                .coerceIn(0, 180)

            shoulder = (90 - y * 90)
                .roundToInt()
                .coerceIn(0, 180)

            sendCurrentAngles()
        }

        Text("ฐาน: $base°")
        Text("ไหล่: $shoulder°")

        Spacer(Modifier.height(16.dp))

        Text(
            "จอยขวา: ข้อศอกและกริปเปอร์",
            style = MaterialTheme.typography.titleMedium
        )

        JoystickPad { x, y ->

            elbow = (90 - y * 90)
                .roundToInt()
                .coerceIn(0, 180)

            grip = (90 + x * 90)
                .roundToInt()
                .coerceIn(0, 180)

            sendCurrentAngles()
        }

        Text("ข้อศอก: $elbow°")
        Text("กริปเปอร์: $grip°")

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {
                base = 90
                shoulder = 90
                elbow = 90
                grip = 90
                sendCurrentAngles()
            }
        ) {
            Text("กลับตำแหน่งกลาง 90°")
        }

        Spacer(Modifier.height(12.dp))

        Text(
            "Bluetooth Classic SPP",
            color = Color.Gray,
            fontSize = 12.sp
        )

        Text(
            "คำสั่ง: S:ฐาน,ไหล่,ข้อศอก,กริปเปอร์",
            color = Color.Gray,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun JoystickPad(
    onMove: (Float, Float) -> Unit
) {

    var knob by remember {
        mutableStateOf(Offset.Zero)
    }

    Canvas(
        modifier = Modifier
            .size(220.dp)
            .padding(8.dp)
            .pointerInput(Unit) {

                detectDragGestures(

                    onDragEnd = {
                        knob = Offset.Zero
                        onMove(0f, 0f)
                    },

                    onDragCancel = {
                        knob = Offset.Zero
                        onMove(0f, 0f)
                    }

                ) { change, _ ->

                    val radius =
                        minOf(size.width, size.height).toFloat() * 0.36f

                    val center = Offset(
                        size.width / 2f,
                        size.height / 2f
                    )

                    val position = change.position - center

                    val distance = sqrt(
                        position.x * position.x +
                        position.y * position.y
                    )

                    val limited = if (distance > radius && distance > 0f) {
                        position * (radius / distance)
                    } else {
                        position
                    }

                    knob = limited

                    onMove(
                        (limited.x / radius).coerceIn(-1f, 1f),
                        (limited.y / radius).coerceIn(-1f, 1f)
                    )

                    change.consume()
                }
            }
    ) {

        val center = Offset(
            size.width / 2f,
            size.height / 2f
        )

        val radius = minOf(size.width, size.height) * 0.42f

        drawCircle(
            color = Color(0xFFE2E8F0),
            radius = radius,
            center = center
        )

        drawCircle(
            color = Color(0xFF94A3B8),
            radius = radius,
            center = center,
            style = Stroke(width = 3f)
        )

        drawLine(
            Color.LightGray,
            Offset(center.x - radius, center.y),
            Offset(center.x + radius, center.y),
            2f
        )

        drawLine(
            Color.LightGray,
            Offset(center.x, center.y - radius),
            Offset(center.x, center.y + radius),
            2f
        )

        drawCircle(
            color = Color(0xFF2563EB),
            radius = size.minDimension * 0.14f,
            center = center + knob
        )
    }
}
