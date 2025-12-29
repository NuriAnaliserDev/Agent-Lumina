package com.example.terminal.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

object NetworkScanner {

    suspend fun findOllamaServer(context: Context): String? {
        return withContext(Dispatchers.IO) {
            // Priority 1: Check Localhost (Termux running on same device)
            if (checkPort("127.0.0.1", 11434)) {
                return@withContext "http://127.0.0.1:11434"
            }
            
            // Priority 2: Scan Local Network
            val subnet = getSubnetAddress(context) ?: return@withContext null
            val potentialIps = (1..254).map { "$subnet.$it" }

            val foundIp = scanIps(potentialIps, 11434)
            
            if (foundIp != null) {
                "http://$foundIp:11434"
            } else {
                null
            }
        }
    }

    private fun getSubnetAddress(context: Context): String? {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val ipAddress = wifiManager.connectionInfo.ipAddress

        // Convert little-endian integer to IP string
        if (ipAddress == 0) return null
        
        val ipString = String.format(
            "%d.%d.%d",
            (ipAddress and 0xff),
            (ipAddress shr 8 and 0xff),
            (ipAddress shr 16 and 0xff)
        )
        return ipString // Returns "192.168.1"
    }

    private suspend fun scanIps(ips: List<String>, port: Int): String? = coroutineScope {
        // Create async tasks for all IPs
        val deferreds = ips.map { ip ->
            async(Dispatchers.IO) {
                if (checkPort(ip, port)) ip else null
            }
        }
        
        // Wait for all and find the first non-null result
        deferreds.awaitAll().firstOrNull { it != null }
    }

    private fun checkPort(ip: String, port: Int): Boolean {
        return try {
            val socket = Socket()
            // Low timeout for fast scanning (100-200ms)
            socket.connect(InetSocketAddress(ip, port), 200)
            socket.close()
            true
        } catch (e: Exception) {
            false
        }
    }
}
