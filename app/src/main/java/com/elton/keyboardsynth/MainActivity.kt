package com.elton.keyboardsynth

import android.app.Activity
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var mm: MidiManager
    private val handler = Handler(Looper.getMainLooper())
    private val open = HashMap<Int, MidiDevice>()
    private val names = HashMap<Int, String>()

    inner class Bridge {
        @JavascriptInterface fun scan() { runOnUiThread { scanDevices() } }
    }

    private inner class Rcv : MidiReceiver() {
        override fun onSend(data: ByteArray, offset: Int, count: Int, timestamp: Long) {
            var i = offset
            val end = offset + count
            while (i < end) {
                val s = data[i].toInt() and 0xFF
                if (s < 0x80) { i++; continue }
                if (s >= 0xF0) { i++; continue }
                val len = if ((s and 0xF0) == 0xC0 || (s and 0xF0) == 0xD0) 2 else 3
                if (i + len > end) break
                val a = data[i + 1].toInt() and 0x7F
                val b = if (len == 3) data[i + 2].toInt() and 0x7F else 0
                web.post { web.evaluateJavascript("window.__midi&&__midi($s,$a,$b)", null) }
                i += len
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadUrl("file:///android_asset/index.html")
        mm = getSystemService(MIDI_SERVICE) as MidiManager
        mm.registerDeviceCallback(object : MidiManager.DeviceCallback() {
            override fun onDeviceAdded(info: MidiDeviceInfo) { connect(info) }
            override fun onDeviceRemoved(info: MidiDeviceInfo) {
                open.remove(info.id)?.close(); names.remove(info.id); report()
            }
        }, handler)
    }

    private fun scanDevices() {
        mm.devices.forEach { connect(it) }
        report()
    }

    private fun connect(info: MidiDeviceInfo) {
        if (info.outputPortCount == 0 || open.containsKey(info.id)) return
        val name = info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "MIDI keyboard"
        mm.openDevice(info, { dev ->
            if (dev != null) {
                open[info.id] = dev
                names[info.id] = name
                dev.openOutputPort(0)?.connect(Rcv())
                report()
            }
        }, handler)
    }

    private fun report() {
        val arr = JSONArray(names.values.toList())
        web.post { web.evaluateJavascript("window.__devices&&__devices($arr)", null) }
    }

    override fun onDestroy() {
        open.values.forEach { try { it.close() } catch (_: Exception) {} }
        super.onDestroy()
    }
}
