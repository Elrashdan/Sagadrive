package dev.drivebridge.app.wireless

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.drivebridge.app.connection.ConnectionPhase
import dev.drivebridge.app.connection.ConnectionStateHolder
import dev.drivebridge.app.connection.WirelessPhase
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.wirelessDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "drivebridge_wireless_cars"
)

data class DiscoveredCar(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val isRemembered: Boolean = false,
)

data class RememberedCar(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val lastConnectedMs: Long,
)

class WirelessCarManager(
    private val context: Context,
    private val connectionState: ConnectionStateHolder,
    private val logger: DiagnosticLogger,
) {
    private val keyRemembered = stringPreferencesKey("remembered_cars_json")
    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private val _discovered = MutableStateFlow<List<DiscoveredCar>>(emptyList())
    val discoveredCars: StateFlow<List<DiscoveredCar>> = _discovered.asStateFlow()

    val rememberedCarsFlow: Flow<List<RememberedCar>> = context.wirelessDataStore.data.map { prefs ->
        parseRemembered(prefs[keyRemembered])
    }

    fun isWifiEnabled(): Boolean {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        return wm?.isWifiEnabled == true
    }

    fun hasNearbyPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun startDiscovery(rememberedIds: Set<String> = emptySet()) {
        if (!isWifiEnabled()) {
            connectionState.setWirelessPhase(WirelessPhase.WIFI_OFF)
            connectionState.setPhase(
                phase = ConnectionPhase.WIFI_OFF,
                detailAr = "قم بتشغيل Wi-Fi للبحث عن شاشة السيارة.",
                detailEn = "Enable Wi-Fi to discover wireless car screens.",
            )
            return
        }

        if (!hasNearbyPermission()) {
            connectionState.setWirelessPhase(WirelessPhase.PERMISSION_REQUIRED)
            return
        }

        stopDiscovery()
        _discovered.value = emptyList()
        connectionState.setWirelessPhase(WirelessPhase.SCANNING)
        connectionState.setPhase(
            phase = ConnectionPhase.SEARCHING,
            detailAr = "جاري البحث عن شاشات السيارات القريبة عبر Wi-Fi…",
            detailEn = "Scanning Wi-Fi for nearby car screens…",
        )

        val mgr = nsdManager ?: run {
            connectionState.setWirelessPhase(WirelessPhase.ERROR)
            return
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                logger.i("WirelessCar", "NSD discovery started for $regType")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                mgr.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            logger.d("WirelessCar", "Resolve failed for ${info.serviceName} (code=$errorCode)")
                        }

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val hostAddr = info.host?.hostAddress ?: return
                            val id = "$hostAddr:${info.port}"
                            val car = DiscoveredCar(
                                id = id,
                                name = info.serviceName,
                                host = hostAddr,
                                port = info.port,
                                isRemembered = rememberedIds.contains(id),
                            )
                            val updated = (_discovered.value.filterNot { it.id == id } + car)
                            _discovered.value = updated
                            connectionState.setWirelessPhase(WirelessPhase.FOUND)
                            connectionState.setPhase(
                                phase = ConnectionPhase.FOUND_NEARBY,
                                detailAr = "تم العثور على ${car.name}",
                                detailEn = "Found nearby: ${car.name}",
                            )
                        }
                    }
                )
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _discovered.value = _discovered.value.filterNot { it.name == serviceInfo.serviceName }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                logger.i("WirelessCar", "NSD discovery stopped")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                logger.w("WirelessCar", "Start discovery failed code=$errorCode")
                connectionState.setWirelessPhase(WirelessPhase.ERROR)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                logger.w("WirelessCar", "Stop discovery failed code=$errorCode")
            }
        }

        discoveryListener = listener
        runCatching {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { err ->
            logger.e("WirelessCar", "NSD discoverServices threw", err)
            connectionState.setWirelessPhase(WirelessPhase.ERROR)
        }
    }

    fun stopDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { nsdManager?.stopServiceDiscovery(listener) }
        if (connectionState.snapshot.value.wirelessPhase == WirelessPhase.SCANNING) {
            connectionState.setWirelessPhase(WirelessPhase.IDLE)
        }
    }

    suspend fun rememberCar(name: String, host: String, port: Int) {
        val id = "$host:$port"
        val current = rememberedCarsFlow.first()
        val entry = RememberedCar(
            id = id,
            name = name.trim().ifEmpty { host },
            host = host.trim(),
            port = port,
            lastConnectedMs = System.currentTimeMillis(),
        )
        val merged = (listOf(entry) + current.filterNot { it.id == id }).take(10)
        context.wirelessDataStore.edit { prefs ->
            prefs[keyRemembered] = serializeRemembered(merged)
        }
    }

    suspend fun forgetCar(id: String) {
        val current = rememberedCarsFlow.first()
        val filtered = current.filterNot { it.id == id }
        context.wirelessDataStore.edit { prefs ->
            prefs[keyRemembered] = serializeRemembered(filtered)
        }
    }

    suspend fun getLastRememberedCar(): RememberedCar? {
        return rememberedCarsFlow.first().maxByOrNull { it.lastConnectedMs }
    }

    private fun parseRemembered(raw: String?): List<RememberedCar> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        RememberedCar(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            host = o.optString("host"),
                            port = o.optInt("port", 5555),
                            lastConnectedMs = o.optLong("lastConnectedMs", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeRemembered(cars: List<RememberedCar>): String {
        return JSONArray().apply {
            cars.forEach { car ->
                put(
                    JSONObject().apply {
                        put("id", car.id)
                        put("name", car.name)
                        put("host", car.host)
                        put("port", car.port)
                        put("lastConnectedMs", car.lastConnectedMs)
                    }
                )
            }
        }.toString()
    }

    companion object {
        const val SERVICE_TYPE = "_drivebridge._tcp."
    }
}
