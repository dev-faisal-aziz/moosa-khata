package com.owesistudio.moosakhata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import java.io.OutputStream
import java.net.Socket
import java.util.UUID

enum class PrintAlign { LEFT, CENTER, RIGHT }

/** Ek parchi line apni shakal ke saath: alignment, bold, double-height rakam. */
data class PrintLine(
    val text: String,
    val align: PrintAlign = PrintAlign.LEFT,
    val bold: Boolean = false,
    val doubleHeight: Boolean = false
)

/**
 * Direct ESC/POS thermal printing. Dynamic text length (no A4 padding),
 * configurable minimal final feed, cut only when enabled/supported.
 * Transports: Bluetooth SPP, Wi-Fi (port 9100), USB bulk.
 */
object ThermalPrinter {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    fun escPos(lines: List<String>, widthMm: Int, feedLines: Int, cut: Boolean): ByteArray {
        val cols = if (widthMm <= 58) 32 else 48
        val out = mutableListOf<Byte>()
        fun add(vararg b: Int) = b.forEach { out.add(it.toByte()) }
        add(0x1B, 0x40) // init
        add(0x1B, 0x61, 0x00) // left align
        for (line in lines) {
            var rest = line
            if (rest.isEmpty()) { add(0x0A); continue }
            while (rest.isNotEmpty()) {
                val chunk = rest.take(cols); rest = rest.drop(cols)
                chunk.toByteArray(Charsets.UTF_8).forEach { out.add(it) }
                add(0x0A)
            }
        }
        repeat(feedLines.coerceIn(0, 10)) { add(0x0A) }
        if (cut) add(0x1D, 0x56, 0x42, 0x00) // partial cut (ignored by printers without cutter)
        return out.toByteArray()
    }

    fun columns(widthMm: Int): Int = if (widthMm <= 58) 32 else 48

    /**
     * Styled parchi: centered bold header, right-aligned rakam, bold balance.
     * Sirf ASCII bheja jata hai — thermal printer Urdu/emoji nahi chhap sakta,
     * is liye khaas nishan pehle saade nishan mein badal diye jate hain.
     * Roll parchi ke aakhir par rukta hai: sirf [feedLines] khaali linein.
     */
    fun escPosStyled(lines: List<PrintLine>, widthMm: Int, feedLines: Int, cut: Boolean): ByteArray {
        val out = mutableListOf<Byte>()
        fun add(vararg b: Int) = b.forEach { out.add(it.toByte()) }
        add(0x1B, 0x40) // init
        for (line in lines) {
            add(0x1B, 0x61, when (line.align) {
                PrintAlign.LEFT -> 0; PrintAlign.CENTER -> 1; PrintAlign.RIGHT -> 2
            })
            add(0x1B, 0x45, if (line.bold) 1 else 0) // bold on/off
            // GS ! : 0x01 = sirf height double (chaudai wohi, rakam kategi nahi)
            add(0x1D, 0x21, if (line.doubleHeight) 0x01 else 0x00)
            printAscii(line.text).toByteArray(Charsets.US_ASCII).forEach { out.add(it) }
            add(0x0A)
        }
        add(0x1B, 0x45, 0); add(0x1D, 0x21, 0x00); add(0x1B, 0x61, 0)
        repeat(feedLines.coerceIn(0, 10)) { add(0x0A) }
        if (cut) add(0x1D, 0x56, 0x42, 0x00) // partial cut (ignored by printers without cutter)
        return out.toByteArray()
    }

    fun printAscii(s: String): String {
        val mapped = s.replace("—", "-").replace("–", "-").replace("·", "-")
            .replace("✓", "").replace("›", ">").replace("’", "'").replace("“", "\"").replace("”", "\"")
        return mapped.filter { it.code in 32..126 }.replace(Regex(" {2,}"), " ").trim()
    }

    @SuppressLint("MissingPermission")
    fun pairedBluetooth(context: Context): List<Pair<String, String>> {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return emptyList()
        val adapter: BluetoothAdapter = manager.adapter ?: return emptyList()
        return try {
            adapter.bondedDevices?.map { (it.name ?: "Printer") to it.address } ?: emptyList()
        } catch (e: SecurityException) { emptyList() }
    }

    @SuppressLint("MissingPermission")
    fun printBluetooth(context: Context, address: String, data: ByteArray) {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val device = manager.adapter.getRemoteDevice(address)
        val socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
        try {
            manager.adapter.cancelDiscovery()
            socket.connect()
            socket.outputStream.use { it.write(data); it.flush() }
            Thread.sleep(300)
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    fun printWifi(ip: String, port: Int, data: ByteArray) {
        Socket(ip, port).use { socket ->
            socket.soTimeout = 10000
            val out: OutputStream = socket.getOutputStream()
            out.write(data); out.flush()
            Thread.sleep(300)
        }
    }

    fun printUsb(context: Context, data: ByteArray) {
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = usb.deviceList.values.firstOrNull()
            ?: throw IllegalStateException("USB printer nahi mila")
        if (!usb.hasPermission(device)) throw IllegalStateException("USB printer permission nahi hai — printer dobara lagayen aur permission den")
        var iface: android.hardware.usb.UsbInterface? = null
        var endpoint: android.hardware.usb.UsbEndpoint? = null
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            for (j in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(j)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_OUT) {
                    iface = intf; endpoint = ep; break
                }
            }
            if (endpoint != null) break
        }
        val ep = endpoint ?: throw IllegalStateException("USB printer endpoint nahi mila")
        val conn = usb.openDevice(device) ?: throw IllegalStateException("USB printer open nahi hua")
        try {
            conn.claimInterface(iface, true)
            var offset = 0
            while (offset < data.size) {
                val chunk = data.copyOfRange(offset, minOf(offset + 4096, data.size))
                val sent = conn.bulkTransfer(ep, chunk, chunk.size, 10000)
                if (sent < 0) throw IllegalStateException("USB print fail ho gaya")
                offset += sent
            }
        } finally {
            try { conn.releaseInterface(iface) } catch (_: Exception) {}
            conn.close()
        }
    }
}
