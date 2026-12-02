package dev.drivebridge.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.drivebridge.app.R
import dev.drivebridge.app.care.CarCareState
import dev.drivebridge.app.care.CarProfileInfo
import dev.drivebridge.app.care.EmergencyContact
import dev.drivebridge.app.care.ExpenseRecord
import dev.drivebridge.app.care.FuelRecord
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.care.MaintenanceRecord
import dev.drivebridge.app.care.Workshop
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CarCareScreen(
    isArabic: Boolean,
    state: CarCareState,
    liveCarState: LiveCarState,
    onUpdateProfile: (CarProfileInfo) -> Unit,
    onAddMaintenance: (MaintenanceRecord) -> Unit,
    onDeleteMaintenance: (String) -> Unit,
    onAddFuel: (FuelRecord) -> Unit,
    onDeleteFuel: (String) -> Unit,
    onAddExpense: (ExpenseRecord) -> Unit,
    onDeleteExpense: (String) -> Unit,
    onUpsertWorkshop: (Workshop) -> Unit,
    onDeleteWorkshop: (String) -> Unit,
    onAddSos: (EmergencyContact) -> Unit,
    onDeleteSos: (String) -> Unit,
    onDialPhone: (String) -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val tabs = listOf(
        stringResource(R.string.care_tab_summary),
        stringResource(R.string.care_tab_maintenance),
        stringResource(R.string.care_tab_fuel),
        stringResource(R.string.care_tab_expenses),
        stringResource(R.string.care_tab_workshops),
        stringResource(R.string.care_tab_sos),
    )

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            containerColor = DriveBridgeColors.SurfaceCard,
            contentColor = DriveBridgeColors.AccentTeal,
            edgePadding = 12.dp,
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title, fontWeight = FontWeight.Bold) },
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (selectedTab) {
                0 -> SummaryTab(isArabic, state, liveCarState, onUpdateProfile)
                1 -> MaintenanceTab(isArabic, today, state.maintenance, onAddMaintenance, onDeleteMaintenance)
                2 -> FuelTab(isArabic, today, state, onAddFuel, onDeleteFuel)
                3 -> ExpensesTab(isArabic, today, state.expenses, onAddExpense, onDeleteExpense)
                4 -> WorkshopsTab(isArabic, state.workshops, onUpsertWorkshop, onDeleteWorkshop, onDialPhone)
                else -> SosTab(isArabic, state.emergencyContacts, onAddSos, onDeleteSos, onDialPhone)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SummaryTab(
    isArabic: Boolean,
    state: CarCareState,
    live: LiveCarState,
    onUpdateProfile: (CarProfileInfo) -> Unit,
) {
    val nextMaint = state.computeNextMaintenance(live.odometerKm)
    var name by remember(state.profile.name) { mutableStateOf(state.profile.name) }
    var plate by remember(state.profile.plateNumber) { mutableStateOf(state.profile.plateNumber) }
    var inspection by remember(state.profile.inspectionDueDate) { mutableStateOf(state.profile.inspectionDueDate) }
    var odo by remember(state.profile.currentOdometerKm) { mutableStateOf(state.profile.currentOdometerKm.toString()) }

    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (isArabic) "الصيانة القادمة وحالة السيارة" else "Upcoming Maintenance & Live State",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (isArabic) {
                    "تغيير الزيت القادم: ${nextMaint.nextOilChangeKm} كم (متبقي ${nextMaint.oilKmRemaining} كم)"
                } else {
                    "Next Oil Change: ${nextMaint.nextOilChangeKm} km (${nextMaint.oilKmRemaining} km remaining)"
                },
                color = DriveBridgeColors.AccentTeal,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (isArabic) {
                    "جدول ${nextMaint.nextMilestone.km} كم (متبقي ${nextMaint.milestoneKmRemaining} كم): ${nextMaint.nextMilestone.tasksAr}"
                } else {
                    "Milestone ${nextMaint.nextMilestone.km} km (${nextMaint.milestoneKmRemaining} km left): ${nextMaint.nextMilestone.tasksEn}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = DriveBridgeColors.TextSecondary,
            )
            Text(
                text = if (isArabic) {
                    "السرعة الحالية: ${live.speedKmh} كم/س · العداد الحي: ${live.odometerKm} كم · متوسط البنزين: ${state.averageKmPerLiter?.let { String.format(Locale.US, "%.1f كم/لتر", it) } ?: "--"}"
                } else {
                    "Live Speed: ${live.speedKmh} km/h · Live ODO: ${live.odometerKm} km · Avg Fuel: ${state.averageKmPerLiter?.let { String.format(Locale.US, "%.1f km/L", it) } ?: "--"}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = DriveBridgeColors.AccentSky,
            )
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (isArabic) "بيانات السيارة" else "Car Profile",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(if (isArabic) "اسم السيارة" else "Car Name", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = plate,
                    onValueChange = { plate = it },
                    label = { Text(if (isArabic) "رقم اللوحة" else "Plate", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = odo,
                    onValueChange = { odo = it.filter(Char::isDigit) },
                    label = { Text(if (isArabic) "العداد (كم)" else "Odometer (km)", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = inspection,
                onValueChange = { inspection = it },
                label = { Text(if (isArabic) "موعد الفحص (YYYY-MM-DD)" else "Inspection due (YYYY-MM-DD)", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    onUpdateProfile(
                        state.profile.copy(
                            name = name.trim().ifEmpty { "My Car" },
                            plateNumber = plate.trim(),
                            inspectionDueDate = inspection.trim(),
                            currentOdometerKm = odo.toIntOrNull() ?: state.profile.currentOdometerKm,
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isArabic) "حفظ بيانات السيارة" else "Save Car Profile", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MaintenanceTab(
    isArabic: Boolean,
    today: String,
    items: List<MaintenanceRecord>,
    onAdd: (MaintenanceRecord) -> Unit,
    onDelete: (String) -> Unit,
) {
    var type by remember { mutableStateOf("") }
    var km by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("") }
    var workshop by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (isArabic) "إضافة سجل صيانة" else "Add Maintenance Record", fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = type,
                onValueChange = { type = it },
                label = { Text(if (isArabic) "نوع الصيانة (مثل: تغيير زيت)" else "Service Type (e.g. Oil Change)", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = km,
                    onValueChange = { km = it.filter(Char::isDigit) },
                    label = { Text(if (isArabic) "العداد (كم)" else "Odometer km", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = cost,
                    onValueChange = { cost = it },
                    label = { Text(if (isArabic) "التكلفة" else "Cost", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = workshop,
                onValueChange = { workshop = it },
                label = { Text(if (isArabic) "الورشة / المركز" else "Workshop", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(if (isArabic) "ملاحظات" else "Notes", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    if (type.isNotBlank()) {
                        onAdd(
                            MaintenanceRecord(
                                id = "m-${System.currentTimeMillis()}",
                                date = today,
                                km = km.toIntOrNull() ?: 0,
                                type = type.trim(),
                                cost = cost.toDoubleOrNull() ?: 0.0,
                                workshop = workshop.trim(),
                                notes = notes.trim(),
                            )
                        )
                        type = ""; km = ""; cost = ""; workshop = ""; notes = ""
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.size(6.dp))
                Text(if (isArabic) "تسجيل الصيانة" else "Save Maintenance")
            }
        }
    }

    items.forEach { rec ->
        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(rec.type, fontWeight = FontWeight.Bold)
                    Text(
                        "${rec.date} · ${rec.km} km · ${rec.cost} · ${rec.workshop}",
                        style = MaterialTheme.typography.bodySmall,
                        color = DriveBridgeColors.TextSecondary,
                    )
                    if (rec.notes.isNotBlank()) {
                        Text(rec.notes, style = MaterialTheme.typography.bodySmall, color = DriveBridgeColors.AccentSky)
                    }
                }
                IconButton(onClick = { onDelete(rec.id) }) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = DriveBridgeColors.AccentRed)
                }
            }
        }
    }
}

@Composable
private fun FuelTab(
    isArabic: Boolean,
    today: String,
    state: CarCareState,
    onAdd: (FuelRecord) -> Unit,
    onDelete: (String) -> Unit,
) {
    var km by remember { mutableStateOf("") }
    var liters by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (isArabic) {
                    "تسجيل تفويل بنزين (المتوسط: ${state.averageKmPerLiter?.let { String.format(Locale.US, "%.1f كم/لتر", it) } ?: "--"})"
                } else {
                    "Log Fuel Fill-Up (Avg: ${state.averageKmPerLiter?.let { String.format(Locale.US, "%.1f km/L", it) } ?: "--"})"
                },
                fontWeight = FontWeight.Bold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = km,
                    onValueChange = { km = it.filter(Char::isDigit) },
                    label = { Text(if (isArabic) "العداد كم" else "Odo km", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = liters,
                    onValueChange = { liters = it },
                    label = { Text(if (isArabic) "اللتر" else "Liters", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = cost,
                    onValueChange = { cost = it },
                    label = { Text(if (isArabic) "السعر" else "Cost", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = {
                    val parsedLiters = liters.toDoubleOrNull() ?: 0.0
                    val parsedKm = km.toIntOrNull() ?: 0
                    if (parsedLiters > 0.0 && parsedKm > 0) {
                        onAdd(
                            FuelRecord(
                                id = "f-${System.currentTimeMillis()}",
                                date = today,
                                km = parsedKm,
                                liters = parsedLiters,
                                cost = cost.toDoubleOrNull() ?: 0.0,
                            )
                        )
                        km = ""; liters = ""; cost = ""
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isArabic) "إضافة تفويل" else "Add Fuel Record")
            }
        }
    }

    state.fuel.forEach { rec ->
        val kmPerL = state.computeKmPerLiter(rec)
        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${rec.date} · ${rec.km} km", fontWeight = FontWeight.Bold)
                    Text(
                        "${rec.liters} L · ${rec.cost} · ${kmPerL?.let { String.format(Locale.US, "%.2f km/L", it) } ?: "--"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = DriveBridgeColors.AccentTeal,
                    )
                }
                IconButton(onClick = { onDelete(rec.id) }) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = DriveBridgeColors.AccentRed)
                }
            }
        }
    }
}

@Composable
private fun ExpensesTab(
    isArabic: Boolean,
    today: String,
    items: List<ExpenseRecord>,
    onAdd: (ExpenseRecord) -> Unit,
    onDelete: (String) -> Unit,
) {
    var category by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (isArabic) "إضافة مصروف" else "Add Expense", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text(if (isArabic) "الفئة (غسيل/رسوم)" else "Category", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1.4f),
                )
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text(if (isArabic) "المبلغ" else "Amount", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(if (isArabic) "ملاحظات" else "Notes", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val amt = amount.toDoubleOrNull() ?: 0.0
                    if (category.isNotBlank() && amt > 0.0) {
                        onAdd(
                            ExpenseRecord(
                                id = "e-${System.currentTimeMillis()}",
                                date = today,
                                category = category.trim(),
                                amount = amt,
                                notes = notes.trim(),
                            )
                        )
                        category = ""; amount = ""; notes = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isArabic) "حفظ المصروف" else "Save Expense")
            }
        }
    }

    items.forEach { rec ->
        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${rec.category} · ${rec.amount}", fontWeight = FontWeight.Bold)
                    Text(
                        "${rec.date} ${rec.notes}",
                        style = MaterialTheme.typography.bodySmall,
                        color = DriveBridgeColors.TextSecondary,
                    )
                }
                IconButton(onClick = { onDelete(rec.id) }) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = DriveBridgeColors.AccentRed)
                }
            }
        }
    }
}

@Composable
private fun WorkshopsTab(
    isArabic: Boolean,
    workshops: List<Workshop>,
    onUpsert: (Workshop) -> Unit,
    onDelete: (String) -> Unit,
    onDialPhone: (String) -> Unit,
) {
    var editingId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (editingId == null) {
                    if (isArabic) "إضافة ورشة / مركز صيانة" else "Add Workshop"
                } else {
                    if (isArabic) "تعديل بيانات الورشة" else "Edit Workshop"
                },
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(if (isArabic) "اسم الورشة" else "Workshop Name", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text(if (isArabic) "رقم الهاتف" else "Phone", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text(if (isArabic) "العنوان" else "Address", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onUpsert(
                            Workshop(
                                id = editingId ?: "w-${System.currentTimeMillis()}",
                                name = name.trim(),
                                phone = phone.trim(),
                                address = address.trim(),
                            )
                        )
                        editingId = null; name = ""; phone = ""; address = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isArabic) "حفظ الورشة" else "Save Workshop")
            }
        }
    }

    workshops.forEach { w ->
        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(w.name, fontWeight = FontWeight.Bold)
                    Text("${w.phone} · ${w.address}", style = MaterialTheme.typography.bodySmall, color = DriveBridgeColors.TextSecondary)
                }
                Row {
                    if (w.phone.isNotBlank()) {
                        IconButton(onClick = { onDialPhone(w.phone) }) {
                            Icon(Icons.Rounded.Phone, contentDescription = null, tint = DriveBridgeColors.AccentTeal)
                        }
                    }
                    IconButton(onClick = {
                        editingId = w.id; name = w.name; phone = w.phone; address = w.address
                    }) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, tint = DriveBridgeColors.AccentSky)
                    }
                    IconButton(onClick = { onDelete(w.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = DriveBridgeColors.AccentRed)
                    }
                }
            }
        }
    }
}

@Composable
private fun SosTab(
    isArabic: Boolean,
    contacts: List<EmergencyContact>,
    onAdd: (EmergencyContact) -> Unit,
    onDelete: (String) -> Unit,
    onDialPhone: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (isArabic) "جهات اتصال الطوارئ (اتصال فوري)" else "SOS Emergency Contacts (One-Tap Call)", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(if (isArabic) "الاسم (ونش/طوارئ)" else "Name", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(if (isArabic) "الرقم" else "Phone", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = {
                    if (name.isNotBlank() && phone.isNotBlank()) {
                        onAdd(EmergencyContact("sos-${System.currentTimeMillis()}", name.trim(), phone.trim()))
                        name = ""; phone = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isArabic) "إضافة جهة طوارئ" else "Add Emergency Contact")
            }
        }
    }

    contacts.forEach { contact ->
        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(contact.name, fontWeight = FontWeight.Bold)
                    Text(contact.phone, style = MaterialTheme.typography.bodySmall, color = DriveBridgeColors.TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { onDialPhone(contact.phone) },
                        colors = ButtonDefaults.buttonColors(containerColor = DriveBridgeColors.AccentRed),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Phone, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("SOS", color = Color.White, fontWeight = FontWeight.ExtraBold)
                    }
                    IconButton(onClick = { onDelete(contact.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = DriveBridgeColors.TextSecondary)
                    }
                }
            }
        }
    }
}
