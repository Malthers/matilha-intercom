// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Mantém o socket do lobo preso à rede Wi-Fi do hotspot do líder.
 *
 * Sem isso, como o hotspot não tem internet, o Android pode mandar os
 * pacotes pelos dados móveis e a voz nunca chega. Também descobre o IP
 * do líder: normalmente ele é o gateway da rede do hotspot.
 */
class NetworkBinder(
    context: Context,
    private val onWifiChanged: (Network?) -> Unit
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @Volatile
    var wifiNetwork: Network? = null
        private set

    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        if (callback != null) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                wifiNetwork = network
                onWifiChanged(network)
            }

            override fun onLost(network: Network) {
                if (wifiNetwork == network) {
                    wifiNetwork = null
                    onWifiChanged(null)
                }
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (wifiNetwork == network) onWifiChanged(network)
            }
        }
        callback = networkCallback
        try {
            connectivityManager.requestNetwork(request, networkCallback)
        } catch (e: Exception) {
            // Alguns aparelhos recusam o pedido; observa a rede existente.
            runCatching { connectivityManager.registerNetworkCallback(request, networkCallback) }
        }
        // Se já estiver no Wi-Fi do líder, aproveita na hora.
        findCurrentWifiNetwork()?.let { network ->
            if (wifiNetwork == null) {
                wifiNetwork = network
                onWifiChanged(network)
            }
        }
    }

    fun stop() {
        callback?.let { runCatching { connectivityManager.unregisterNetworkCallback(it) } }
        callback = null
        wifiNetwork = null
    }

    /** IP do líder = gateway da rede Wi-Fi, quando dá para descobrir. */
    fun gatewayAddress(): InetAddress? {
        val network = wifiNetwork ?: findCurrentWifiNetwork()
        if (network != null) {
            val linkProperties = runCatching {
                connectivityManager.getLinkProperties(network)
            }.getOrNull()
            linkProperties?.routes
                ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                ?.gateway
                ?.let { return it }
            // Sem rota padrão: o gateway costuma ser o .1 da mesma sub-rede.
            linkProperties?.linkAddresses
                ?.firstOrNull { it.address is Inet4Address }
                ?.address
                ?.let { local ->
                    val bytes = (local as Inet4Address).address
                    if (bytes.size == 4) {
                        bytes[3] = 1
                        runCatching { InetAddress.getByAddress(bytes) }
                            .getOrNull()
                            ?.let { return it }
                    }
                }
        }
        // Último recurso: DHCP do Wi-Fi (API antiga, ainda presente).
        return runCatching {
            val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val gatewayInt = wifiManager.dhcpInfo?.gateway ?: 0
            if (gatewayInt == 0) null else InetAddress.getByAddress(
                byteArrayOf(
                    (gatewayInt and 0xFF).toByte(),
                    (gatewayInt shr 8 and 0xFF).toByte(),
                    (gatewayInt shr 16 and 0xFF).toByte(),
                    (gatewayInt shr 24 and 0xFF).toByte()
                )
            )
        }.getOrNull()
    }

    private fun findCurrentWifiNetwork(): Network? =
        runCatching {
            connectivityManager.allNetworks.firstOrNull { network ->
                connectivityManager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }.getOrNull()
}
