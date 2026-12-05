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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.roundToInt

private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

class MainActivity : ComponentActivity() {
    private val adapter: BluetoothAdapter? by lazy { BluetoothAdapter.getDefaultAdapter() }
    private var socket: BluetoothSocket? = null
    private var outputStatus by mutableStateOf("ยังไม่เชื่อมต่อ")
    private var devices by mutableStateOf(listOf<BluetoothDevice>())
    private var selected by mutableStateOf<BluetoothDevice?>(null)
    private var hasPermission by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result -> hasPermission = result.values.all { it } ; if (hasPermission) loadPaired() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestBtPermission()
        setContent {
            MaterialTheme {
                JoystickScreen(
                    status = outputStatus,
                    deviceNames = devices.map { d -> "${safeName(d)}  (${d.address})" },
                    onRefresh = { if (hasPermission) loadPaired() else requestBtPermission() },
                    onSelect = { index -> selected = devices.getOrNull(index) },
                    onConnect = { connect() },
                    onDisconnect = { disconnect() },
                    onAngles = { a -> sendAngles(a) }
                )
            }
        }
    }

    private fun requestBtPermission() {
        val perms = if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        else arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
        permissionLauncher.launch(perms)
    }

    @Suppress("MissingPermission")
    private fun loadPaired() {
        try {
            devices = adapter?.bondedDevices?.toList()?.sortedBy { it.name ?: it.address } ?: emptyList()
            if (selected == null) selected = devices.firstOrNull()
            outputStatus = if (devices.isEmpty()) "ยังไม่มีอุปกรณ์ที่จับคู่ไว้ — Pair กับ Raspberry Pi ใน Settings ก่อน" else "พบอุปกรณ์ที่จับคู่ ${devices.size} เครื่อง"
        } catch (e: Exception) { outputStatus = "Bluetooth: ${e.message}" }
    }

    private fun safeName(d: BluetoothDevice) = try { d.name ?: "Bluetooth device" } catch (_: Exception) { "Bluetooth device" }

    @Suppress("MissingPermission")
    private fun connect() {
        val d = selected ?: run { outputStatus = "เลือก Raspberry Pi ก่อน"; return }
        Thread {
            try {
                socket?.close()
                val s = d.createRfcommSocketToServiceRecord(SPP_UUID)
                s.connect()
                socket = s
                runOnUiThread { outputStatus = "เชื่อมต่อแล้ว: ${safeName(d)}" }
                sendAngles(intArrayOf(90, 90, 90, 90))
            } catch (e: Exception) {
                runOnUiThread { outputStatus = "เชื่อมต่อไม่สำเร็จ: ${e.message}" }
                try { socket?.close() } catch (_: Exception) {}
                socket = null
            }
        }.start()
    }

    private fun sendAngles(a: IntArray) {
        val s = socket ?: return
        val line = "S:${a.joinToString(",")}\n"
        Thread {
            try { synchronized(s) { s.outputStream.write(line.toByteArray(Charsets.UTF_8)); s.outputStream.flush() } }
            catch (e: Exception) { runOnUiThread { outputStatus = "Bluetooth หลุด: ${e.message}" }; disconnect() }
        }.start()
    }

    private fun disconnect() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        outputStatus = "ตัดการเชื่อมต่อแล้ว"
    }

    override fun onDestroy() { disconnect(); super.onDestroy() }
}

@Composable
private fun JoystickScreen(
    status: String, deviceNames: List<String>, onRefresh: () -> Unit,
    onSelect: (Int) -> Unit, onConnect: () -> Unit, onDisconnect: () -> Unit,
    onAngles: (IntArray) -> Unit
) {
    var selectedIndex by remember { mutableIntStateOf(0) }
    var base by remember { mutableIntStateOf(90) }
    var shoulder by remember { mutableIntStateOf(90) }
    var elbow by remember { mutableIntStateOf(90) }
    var grip by remember { mutableIntStateOf(90) }
    val scope = rememberCoroutineScope()

    fun updateAndSend() {
        onAngles(intArrayOf(base, shoulder, elbow, grip))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("BIONIC ARM", fontSize = 25.sp)
        Text("Bluetooth Joystick • Raspberry Pi 4", color = Color.Gray)
        Spacer(Modifier.height(12.dp))
        Text(status, style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onRefresh) { Text("ค้นหาอุปกรณ์ที่ Pair") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onConnect) { Text("เชื่อมต่อ") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onDisconnect) { Text("ตัด") }
        }
        if (deviceNames.isEmpty()) Text("ไปที่ Settings > Bluetooth แล้ว Pair กับ Raspberry Pi ก่อน", color = Color.Red)
        else {
            Text("อุปกรณ์ที่จับคู่แล้ว")
            deviceNames.forEachIndexed { i, name ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selectedIndex == i, onClick = { selectedIndex = i; onSelect(i) })
                    Text(name, fontSize = 12.sp)
                }
            }
        }
        Divider(Modifier.padding(vertical = 12.dp))
        Text("จอยซ้าย: ฐาน + ไหล่", style = MaterialTheme.typography.titleMedium)
        JoystickPad { x, y ->
            base = (90 + x * 90).roundToInt().coerceIn(0, 180)
            shoulder = (90 - y * 90).roundToInt().coerceIn(0, 180)
            updateAndSend()
        }
        Text("ฐาน $base°     ไหล่ $shoulder°")
        Spacer(Modifier.height(12.dp))
        Text("จอยขวา: ข้อศอก + กริปเปอร์", style = MaterialTheme.typography.titleMedium)
        JoystickPad { x, y ->
            elbow = (90 - y * 90).roundToInt().coerceIn(0, 180)
            grip = (90 + x * 90).roundToInt().coerceIn(0, 180)
            updateAndSend()
        }
        Text("ข้อศอก $elbow°     กริปเปอร์ $grip°")
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = {
            base = 90; shoulder = 90; elbow = 90; grip = 90; updateAndSend()
        }) { Text("กลับตำแหน่งกลาง (90°)") }
        Text("ปล่อยนิ้วแล้วจอยจะกลับกลาง แต่เซอร์โวจะค้างค่าล่าสุด", fontSize = 11.sp, color = Color.Gray)
    }
}

@Composable
private fun JoystickPad(onMove: (Float, Float) -> Unit) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    Canvas(
        Modifier.size(220.dp).padding(8.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { knob = Offset.Zero; onMove(0f, 0f) },
                    onDragCancel = { knob = Offset.Zero; onMove(0f, 0f) }
                ) { change, _ ->
                    val radius = size.minDimension * 0.36f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val p = change.position - center
                    val length = hypot(p.x, p.y)
                    val limited = if (length > radius) p * (radius / length) else p
                    knob = limited
                    onMove((limited.x / radius).coerceIn(-1f, 1f), (limited.y / radius).coerceIn(-1f, 1f))
                    change.consume()
                }
            }
    ) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.42f
        drawCircle(Color(0xFFE2E8F0), r, c)
        drawCircle(Color(0xFF94A3B8), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
        drawLine(Color.LightGray, Offset(c.x-r, c.y), Offset(c.x+r, c.y), 2f)
        drawLine(Color.LightGray, Offset(c.x, c.y-r), Offset(c.x, c.y+r), 2f)
        drawCircle(Color(0xFF2563EB), size.minDimension * 0.14f, c + knob)
    }
}
