package com.offlineexam.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.nio.charset.StandardCharsets

object Net {
    const val QR_PREFIX = "offlineexam://"
    private val addressRegex = Regex("^[A-Za-z0-9.\\-]+(:\\d{1,5})?$")

    /** Accepts "192.168.43.1", "192.168.43.1:8080" or the QR text, returns "host:port". */
    fun normalizeAddress(input: String): String? {
        var s = input.trim()
        if (s.startsWith(QR_PREFIX, ignoreCase = true)) s = s.substring(QR_PREFIX.length)
        if (s.startsWith("http://", ignoreCase = true)) s = s.substring(7)
        s = s.trim().trimEnd('/')
        if (s.isEmpty() || !addressRegex.matches(s)) return null
        if (!s.contains(':')) s += ":${ExamServer.PORT}"
        return s
    }

    @Throws(IOException::class)
    fun post(addr: String, path: String, body: JSONObject, timeoutMs: Int = 5000): JSONObject {
        val conn = URL("http://$addr$path").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.useCaches = false
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Connection", "close")
            val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: throw IOException("HTTP $code"))
            val text = stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            return JSONObject(text)
        } catch (e: org.json.JSONException) {
            throw IOException("Bad reply from teacher's phone")
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads a file (e.g. a question picture) from the teacher's phone. */
    @Throws(IOException::class)
    fun getBytes(addr: String, path: String, timeoutMs: Int = 15000): ByteArray {
        val conn = URL("http://$addr$path").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("Connection", "close")
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * A hotspot/router with no internet makes Android send traffic over mobile data instead.
     * Binding the app to the Wi-Fi network makes sure we always talk to the teacher over Wi-Fi.
     */
    @Suppress("DEPRECATION")
    fun bindToWifi(ctx: Context): Boolean {
        return try {
            val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    cm.bindProcessToNetwork(n)
                    return true
                }
            }
            cm.bindProcessToNetwork(null)
            false
        } catch (e: Exception) {
            false
        }
    }

    /** The teacher phone's own addresses, best guess first (hotspot, then Wi-Fi). */
    fun localAddresses(): List<String> {
        val found = ArrayList<Pair<Int, String>>()
        try {
            val ifs = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (ni in ifs.toList()) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase()
                val rank = when {
                    name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 0
                    name.startsWith("wlan") || name.startsWith("eth") -> 1
                    name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun") ||
                        name.startsWith("v4-") || name.startsWith("dummy") || name.startsWith("ipsec") -> 9
                    else -> 5
                }
                for (a in ni.inetAddresses.toList()) {
                    if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) {
                        val ip = a.hostAddress ?: continue
                        found.add(Pair(rank, ip))
                    }
                }
            }
        } catch (e: Exception) {
        }
        return found.sortedBy { it.first }.map { "${it.second}:${ExamServer.PORT}" }.distinct()
    }
}
