package dev.drivebridge.app.care

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.carCareDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "drivebridge_car_care"
)

data class CarProfileInfo(
    val name: String = "My Car",
    val plateNumber: String = "",
    val inspectionDueDate: String = "",
    val currentOdometerKm: Int = 0,
    val oilIntervalKm: Int = 10_000,
)

data class MaintenanceRecord(
    val id: String,
    val date: String,
    val km: Int,
    val type: String,
    val cost: Double,
    val workshop: String,
    val notes: String,
)

data class FuelRecord(
    val id: String,
    val date: String,
    val km: Int,
    val liters: Double,
    val cost: Double,
)

data class ExpenseRecord(
    val id: String,
    val date: String,
    val category: String,
    val amount: Double,
    val notes: String,
)

data class Workshop(
    val id: String,
    val name: String,
    val phone: String,
    val address: String,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
)

data class EmergencyContact(
    val id: String,
    val name: String,
    val phone: String,
)

data class MilestoneItem(
    val km: Int,
    val tasksAr: String,
    val tasksEn: String,
)

data class NextMaintenanceInfo(
    val nextOilChangeKm: Int,
    val oilKmRemaining: Int,
    val nextMilestone: MilestoneItem,
    val milestoneKmRemaining: Int,
)

data class LiveCarState(
    val speedKmh: Int = 0,
    val odometerKm: Int = 0,
    val headlampsOn: Boolean = false,
    val headingDeg: Float = 0f,
)

data class CarCareState(
    val profile: CarProfileInfo = CarProfileInfo(),
    val maintenance: List<MaintenanceRecord> = emptyList(),
    val fuel: List<FuelRecord> = emptyList(),
    val expenses: List<ExpenseRecord> = emptyList(),
    val workshops: List<Workshop> = emptyList(),
    val emergencyContacts: List<EmergencyContact> = emptyList(),
) {
    /**
     * Computes km/L for a specific fuel record by comparing odometer delta against the previous fill-up.
     */
    fun computeKmPerLiter(record: FuelRecord): Double? {
        if (record.liters <= 0.0) return null
        val sorted = fuel.sortedBy { it.km }
        val idx = sorted.indexOfFirst { it.id == record.id }
        if (idx <= 0) return null
        val prev = sorted[idx - 1]
        val deltaKm = record.km - prev.km
        if (deltaKm <= 0) return null
        return deltaKm / record.liters
    }

    val averageKmPerLiter: Double?
        get() {
            val values = fuel.mapNotNull { computeKmPerLiter(it) }
            if (values.isEmpty()) return null
            return values.average()
        }

    fun computeNextMaintenance(liveOdometerKm: Int): NextMaintenanceInfo {
        val effectiveOdo = maxOf(
            profile.currentOdometerKm,
            liveOdometerKm,
            maintenance.maxOfOrNull { it.km } ?: 0,
            fuel.maxOfOrNull { it.km } ?: 0,
        )
        val lastOilKm = maintenance
            .filter {
                it.type.contains("oil", ignoreCase = true) || it.type.contains("زيت")
            }
            .maxOfOrNull { it.km } ?: 0

        val interval = profile.oilIntervalKm.coerceAtLeast(3_000)
        val nextOilKm = if (lastOilKm > 0) lastOilKm + interval else ((effectiveOdo / interval) + 1) * interval
        val oilRem = (nextOilKm - effectiveOdo).coerceAtLeast(0)

        val nextMilestone = DEFAULT_MILESTONES.firstOrNull { it.km > effectiveOdo }
            ?: MilestoneItem(
                km = ((effectiveOdo / 20_000) + 1) * 20_000,
                tasksAr = "فحص شامل للزيوت والفلاتر والفرامل والسيور",
                tasksEn = "Full inspection: fluids, filters, brakes, and belts",
            )
        val milestoneRem = (nextMilestone.km - effectiveOdo).coerceAtLeast(0)

        return NextMaintenanceInfo(
            nextOilChangeKm = nextOilKm,
            oilKmRemaining = oilRem,
            nextMilestone = nextMilestone,
            milestoneKmRemaining = milestoneRem,
        )
    }

    companion object {
        val DEFAULT_MILESTONES = listOf(
            MilestoneItem(10_000, "تغيير زيت المحرك وفلتر الزيت وفحص الإطارات", "Engine oil & filter change, tire rotation"),
            MilestoneItem(20_000, "زيت + فلاتر هواء وتكييف + فحص تيل الفرامل", "Oil, air & cabin filters, brake pad check"),
            MilestoneItem(40_000, "تغيير بوجيهات + زيت فتيس + فلتر بنزين + سائل فرامل", "Spark plugs, ATF check/change, fuel filter, brake fluid"),
            MilestoneItem(60_000, "فحص سير المجموعة + صيانة شاملة للزيوت والفلاتر", "Drive belt inspection + major fluid & filter service"),
            MilestoneItem(80_000, "تغيير زيت الفتيس + سائل التبريد + فحص العفشة", "Transmission oil, coolant flush, suspension inspection"),
            MilestoneItem(100_000, "سير الكاتينة/الجنزير + طرمبة المياه + صيانة كبرى", "Timing kit check/service, water pump, major overhaul"),
        )
    }
}

class CarCareRepository(private val context: Context) {
    private val keyJson = stringPreferencesKey("car_care_state_json")

    private val _liveCarState = MutableStateFlow(LiveCarState())
    val liveCarState: StateFlow<LiveCarState> = _liveCarState.asStateFlow()

    val stateFlow: Flow<CarCareState> = context.carCareDataStore.data.map { prefs ->
        val raw = prefs[keyJson]
        if (raw.isNullOrBlank()) CarCareState() else deserialize(raw)
    }

    fun updateLiveCarState(state: LiveCarState) {
        _liveCarState.value = state
    }

    suspend fun updateProfile(profile: CarProfileInfo) = editState { it.copy(profile = profile) }

    suspend fun addMaintenance(record: MaintenanceRecord) = editState { cur ->
        val nextOdo = maxOf(cur.profile.currentOdometerKm, record.km)
        cur.copy(
            profile = cur.profile.copy(currentOdometerKm = nextOdo),
            maintenance = listOf(record) + cur.maintenance,
        )
    }

    suspend fun deleteMaintenance(id: String) = editState { cur ->
        cur.copy(maintenance = cur.maintenance.filterNot { it.id == id })
    }

    suspend fun addFuel(record: FuelRecord) = editState { cur ->
        val nextOdo = maxOf(cur.profile.currentOdometerKm, record.km)
        cur.copy(
            profile = cur.profile.copy(currentOdometerKm = nextOdo),
            fuel = listOf(record) + cur.fuel,
        )
    }

    suspend fun deleteFuel(id: String) = editState { cur ->
        cur.copy(fuel = cur.fuel.filterNot { it.id == id })
    }

    suspend fun addExpense(record: ExpenseRecord) = editState { cur ->
        cur.copy(expenses = listOf(record) + cur.expenses)
    }

    suspend fun deleteExpense(id: String) = editState { cur ->
        cur.copy(expenses = cur.expenses.filterNot { it.id == id })
    }

    suspend fun upsertWorkshop(workshop: Workshop) = editState { cur ->
        val exists = cur.workshops.any { it.id == workshop.id }
        val updated = if (exists) {
            cur.workshops.map { if (it.id == workshop.id) workshop else it }
        } else {
            listOf(workshop) + cur.workshops
        }
        cur.copy(workshops = updated)
    }

    suspend fun deleteWorkshop(id: String) = editState { cur ->
        cur.copy(workshops = cur.workshops.filterNot { it.id == id })
    }

    suspend fun addEmergencyContact(contact: EmergencyContact) = editState { cur ->
        cur.copy(emergencyContacts = listOf(contact) + cur.emergencyContacts)
    }

    suspend fun deleteEmergencyContact(id: String) = editState { cur ->
        cur.copy(emergencyContacts = cur.emergencyContacts.filterNot { it.id == id })
    }

    private suspend fun editState(transform: (CarCareState) -> CarCareState) {
        val current = stateFlow.first()
        val updated = transform(current)
        context.carCareDataStore.edit { prefs ->
            prefs[keyJson] = serialize(updated)
        }
    }

    private fun serialize(state: CarCareState): String {
        val root = JSONObject()
        root.put(
            "profile",
            JSONObject().apply {
                put("name", state.profile.name)
                put("plateNumber", state.profile.plateNumber)
                put("inspectionDueDate", state.profile.inspectionDueDate)
                put("currentOdometerKm", state.profile.currentOdometerKm)
                put("oilIntervalKm", state.profile.oilIntervalKm)
            }
        )
        root.put(
            "maintenance",
            JSONArray().apply {
                state.maintenance.forEach { m ->
                    put(
                        JSONObject().apply {
                            put("id", m.id)
                            put("date", m.date)
                            put("km", m.km)
                            put("type", m.type)
                            put("cost", m.cost)
                            put("workshop", m.workshop)
                            put("notes", m.notes)
                        }
                    )
                }
            }
        )
        root.put(
            "fuel",
            JSONArray().apply {
                state.fuel.forEach { f ->
                    put(
                        JSONObject().apply {
                            put("id", f.id)
                            put("date", f.date)
                            put("km", f.km)
                            put("liters", f.liters)
                            put("cost", f.cost)
                        }
                    )
                }
            }
        )
        root.put(
            "expenses",
            JSONArray().apply {
                state.expenses.forEach { e ->
                    put(
                        JSONObject().apply {
                            put("id", e.id)
                            put("date", e.date)
                            put("category", e.category)
                            put("amount", e.amount)
                            put("notes", e.notes)
                        }
                    )
                }
            }
        )
        root.put(
            "workshops",
            JSONArray().apply {
                state.workshops.forEach { w ->
                    put(
                        JSONObject().apply {
                            put("id", w.id)
                            put("name", w.name)
                            put("phone", w.phone)
                            put("address", w.address)
                            put("lat", w.lat)
                            put("lng", w.lng)
                        }
                    )
                }
            }
        )
        root.put(
            "sos",
            JSONArray().apply {
                state.emergencyContacts.forEach { c ->
                    put(
                        JSONObject().apply {
                            put("id", c.id)
                            put("name", c.name)
                            put("phone", c.phone)
                        }
                    )
                }
            }
        )
        return root.toString()
    }

    private fun deserialize(raw: String): CarCareState = runCatching {
        val root = JSONObject(raw)
        val pObj = root.optJSONObject("profile")
        val profile = if (pObj != null) {
            CarProfileInfo(
                name = pObj.optString("name", "My Car"),
                plateNumber = pObj.optString("plateNumber", ""),
                inspectionDueDate = pObj.optString("inspectionDueDate", ""),
                currentOdometerKm = pObj.optInt("currentOdometerKm", 0),
                oilIntervalKm = pObj.optInt("oilIntervalKm", 10_000),
            )
        } else {
            CarProfileInfo()
        }

        val maintenance = root.optJSONArray("maintenance").toList { o ->
            MaintenanceRecord(
                id = o.optString("id"),
                date = o.optString("date"),
                km = o.optInt("km"),
                type = o.optString("type"),
                cost = o.optDouble("cost"),
                workshop = o.optString("workshop"),
                notes = o.optString("notes"),
            )
        }
        val fuel = root.optJSONArray("fuel").toList { o ->
            FuelRecord(
                id = o.optString("id"),
                date = o.optString("date"),
                km = o.optInt("km"),
                liters = o.optDouble("liters"),
                cost = o.optDouble("cost"),
            )
        }
        val expenses = root.optJSONArray("expenses").toList { o ->
            ExpenseRecord(
                id = o.optString("id"),
                date = o.optString("date"),
                category = o.optString("category"),
                amount = o.optDouble("amount"),
                notes = o.optString("notes"),
            )
        }
        val workshops = root.optJSONArray("workshops").toList { o ->
            Workshop(
                id = o.optString("id"),
                name = o.optString("name"),
                phone = o.optString("phone"),
                address = o.optString("address"),
                lat = o.optDouble("lat"),
                lng = o.optDouble("lng"),
            )
        }
        val sos = root.optJSONArray("sos").toList { o ->
            EmergencyContact(
                id = o.optString("id"),
                name = o.optString("name"),
                phone = o.optString("phone"),
            )
        }
        CarCareState(profile, maintenance, fuel, expenses, workshops, sos)
    }.getOrDefault(CarCareState())

    private fun <T> JSONArray?.toList(mapper: (JSONObject) -> T): List<T> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                optJSONObject(i)?.let { add(mapper(it)) }
            }
        }
    }
}
