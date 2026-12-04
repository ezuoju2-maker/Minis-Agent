package com.openminis.app.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Wireless debugging advertises itself over DNS-SD. Asking the platform resolver
 * is far more reliable than shelling `adb mdns` from inside PRoot, where
 * multicast is a coin flip and the daemon may not even be up yet.
 */
object AdbNsdDiscovery {

    private const val TAG = "AdbNsd"
    const val PAIRING = "_adb-tls-pairing._tcp"
    const val CONNECT = "_adb-tls-connect._tcp"
    private const val CACHE_TTL_MS = 8_000L

    private class Entry(val port: Int, val at: Long)

    private val cache = HashMap<String, Entry>()

    suspend fun portOf(context: Context, serviceType: String, timeoutMs: Long = 4_500): Int? {
        cache[serviceType]?.let { if (System.currentTimeMillis() - it.at < CACHE_TTL_MS) return it.port }
        val port = withTimeoutOrNull(timeoutMs) {
            val multicast = acquireMulticast(context)
            try {
                resolve(context, serviceType)
            } finally {
                runCatching { multicast?.release() }
            }
        }
        if (port != null && port in 1..65535) {
            synchronized(cache) { cache[serviceType] = Entry(port, System.currentTimeMillis()) }
            return port
        }
        return null
    }

    fun invalidate() {
        synchronized(cache) { cache.clear() }
    }

    private suspend fun resolve(context: Context, serviceType: String): Int? =
        suspendCancellableCoroutine { cont ->
            val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
            if (nsd == null) {
                cont.resume(null)
                return@suspendCancellableCoroutine
            }
            var discovery: NsdManager.DiscoveryListener? = null
            var settled = false

            fun finish(port: Int?) {
                if (settled) return
                settled = true
                runCatching { discovery?.let { nsd.stopServiceDiscovery(it) } }
                if (cont.isActive) cont.resume(port)
            }

            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}

                override fun onServiceFound(info: NsdServiceInfo) {
                    if (settled) return
                    runCatching {
                        nsd.resolveService(info, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                                // Keep listening: another instance may resolve.
                                AppLogger.info(TAG, "resolve failed $serviceType code=$errorCode")
                            }

                            override fun onServiceResolved(info: NsdServiceInfo) {
                                AppLogger.info(TAG, "resolved $serviceType -> ${info.host}:${info.port}")
                                finish(info.port)
                            }
                        })
                    }.onFailure { finish(null) }
                }

                override fun onServiceLost(info: NsdServiceInfo) {}

                override fun onDiscoveryStopped(serviceType: String) {}

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    AppLogger.info(TAG, "discovery start failed $serviceType code=$errorCode")
                    finish(null)
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            discovery = listener
            cont.invokeOnCancellation {
                runCatching { nsd.stopServiceDiscovery(listener) }
            }
            runCatching {
                nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure { finish(null) }
        }

    private fun acquireMulticast(context: Context): WifiManager.MulticastLock? = runCatching {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wifi?.createMulticastLock("minis-adb-nsd")?.apply {
            setReferenceCounted(false)
            acquire(6_000)
        }
    }.getOrNull()
}
