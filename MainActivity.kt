package com.thermodz.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import android.media.AudioManager
import android.media.ToneGenerator
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val spp = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var socket: BluetoothSocket? = null
    @Volatile private var running = false
    private var maxTemp = Int.MIN_VALUE
    private var alarmLimit = 105
    private var alarmPlayed = false
    private lateinit var tempText: TextView
    private lateinit var statusText: TextView
    private lateinit var maxText: TextView
    private lateinit var alarmText: TextView
    private lateinit var connectButton: Button
    private lateinit var deviceButton: Button
    private lateinit var tone: ToneGenerator
    private var selected: BluetoothDevice? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tone = ToneGenerator(AudioManager.STREAM_ALARM, 85)
        buildUi()
        requestBtPermission()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(Color.rgb(12, 18, 29))
        }
        fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) setTypeface(null, Typeface.BOLD)
        }
        root.addView(label("THERMO DZ", 25f, Color.WHITE, true))
        root.addView(label("مراقبة حرارة المحرك عبر OBD2", 16f, Color.LTGRAY))
        statusText = label("غير متصل بجهاز ELM327", 14f, Color.rgb(255, 190, 80))
        statusText.setPadding(0, 22, 0, 18); root.addView(statusText)
        val gauge = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(24, 35, 52)); setPadding(24, 32, 24, 32)
        }
        gauge.addView(label("حرارة سائل التبريد", 18f, Color.LTGRAY))
        tempText = label("--°C", 62f, Color.rgb(80, 190, 255), true)
        tempText.setPadding(0, 12, 0, 8); gauge.addView(tempText)
        gauge.addView(label("ENGINE COOLANT", 12f, Color.GRAY))
        root.addView(gauge, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(0, 10, 0, 18) })
        maxText = label("أعلى حرارة مسجلة: --°C", 16f, Color.WHITE)
        root.addView(maxText)
        alarmText = label("حد التنبيه: 105°C", 16f, Color.rgb(255, 190, 80))
        root.addView(alarmText)
        val seek = SeekBar(this).apply { max = 40; progress = 25 }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { alarmLimit = 80 + p; alarmText.text = "حد التنبيه: ${alarmLimit}°C"; alarmPlayed = false }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(seek)
        deviceButton = Button(this).apply { text = "اختيار جهاز ELM327 المقترن"; setOnClickListener { chooseDevice() } }
        root.addView(deviceButton, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 14, 0, 4) })
        connectButton = Button(this).apply { text = "اتصال وبدء القياس"; setOnClickListener { if (running) disconnect() else connect() } }
        root.addView(connectButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(label("يتطلب محول ELM327 يدعم Bluetooth Classic وبيانات PID 0105", 11f, Color.GRAY).apply { setPadding(0, 14, 0, 0) })
        setContentView(root)
    }

    private fun requestBtPermission() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 42)
        }
    }

    private fun adapter(): BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()

    private fun chooseDevice() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestBtPermission(); return
        }
        val devices = try { adapter()?.bondedDevices?.toList().orEmpty() } catch (_: SecurityException) { emptyList() }
        if (devices.isEmpty()) { statusText.text = "لا توجد أجهزة مقترنة. اربط ELM327 من إعدادات Bluetooth أولاً."; return }
        val names = devices.map { "${it.name ?: "Bluetooth"}  (${it.address})" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("اختر محول OBD2").setItems(names) { _, which ->
            selected = devices[which]; deviceButton.text = selected?.name ?: "تم اختيار الجهاز"
            statusText.text = "الجهاز المحدد: ${selected?.name ?: "ELM327"}"
        }.setNegativeButton("إلغاء", null).show()
    }

    private fun connect() {
        if (selected == null) { chooseDevice(); return }
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) { requestBtPermission(); return }
        val dev = selected ?: return
        running = true; connectButton.text = "إيقاف القياس"; statusText.text = "جارٍ الاتصال..."
        thread {
            try {
                adapter()?.cancelDiscovery()
                val s = dev.createRfcommSocketToServiceRecord(spp)
                socket = s; s.connect()
                val input = s.inputStream; val output = s.outputStream
                listOf("ATZ", "ATE0", "ATL0", "ATS1", "ATH0", "ATSP0").forEach { command(output, input, it, 1800) }
                runOnUiThread { statusText.text = "متصل — جارٍ قراءة حرارة المحرك" }
                while (running && s.isConnected) {
                    val response = command(output, input, "0105", 2500)
                    val temp = parseCoolant(response)
                    if (temp != null) runOnUiThread { showTemperature(temp) }
                    else runOnUiThread { statusText.text = "متصل، لكن السيارة لم تُرجع PID 0105" }
                    Thread.sleep(1000)
                }
            } catch (e: Exception) {
                runOnUiThread { statusText.text = "تعذر الاتصال: ${e.message ?: "تحقق من الجهاز"}"; disconnectUi() }
            }
        }
    }

    private fun command(out: OutputStream, input: InputStream, cmd: String, timeout: Long): String {
        while (input.available() > 0) input.read()
        out.write((cmd + "\r").toByteArray(Charsets.US_ASCII)); out.flush()
        val result = StringBuilder(); val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeout) {
            while (input.available() > 0) {
                val c = input.read().toChar()
                if (c == '>') return result.toString()
                result.append(c)
            }
            Thread.sleep(20)
        }
        return result.toString()
    }

    private fun parseCoolant(raw: String): Int? {
        val clean = raw.uppercase().replace(Regex("[^0-9A-F]"), " ")
        val tokens = clean.trim().split(Regex("\\s+")).filter { it.length == 2 }
        for (i in 0 until tokens.size - 2) {
            if (tokens[i] == "41" && tokens[i + 1] == "05") {
                return tokens[i + 2].toIntOrNull(16)?.minus(40)
            }
        }
        return null
    }

    private fun showTemperature(t: Int) {
        tempText.text = "${t}°C"
        tempText.setTextColor(if (t >= alarmLimit) Color.RED else if (t >= 95) Color.rgb(255, 170, 55) else Color.rgb(80, 190, 255))
        statusText.text = "متصل — تحديث مباشر"
        if (t > maxTemp) { maxTemp = t; maxText.text = "أعلى حرارة مسجلة: ${maxTemp}°C" }
        if (t >= alarmLimit && !alarmPlayed) { tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1000); alarmPlayed = true }
        if (t < alarmLimit - 3) alarmPlayed = false
    }

    private fun disconnect() { running = false; try { socket?.close() } catch (_: Exception) {}; socket = null; disconnectUi() }
    private fun disconnectUi() { running = false; connectButton.text = "اتصال وبدء القياس"; if (isFinishing.not()) statusText.text = "غير متصل" }
    override fun onDestroy() { disconnect(); tone.release(); super.onDestroy() }
}
