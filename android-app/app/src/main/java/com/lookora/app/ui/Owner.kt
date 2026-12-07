package com.lookora.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lookora.app.LookoraModel
import com.lookora.app.data.*
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Currency
import java.util.Locale

@Composable
internal fun Studios(model: LookoraModel, open: (String) -> Unit) {
    var create by rememberSaveable { mutableStateOf(false) }
    Page {
        Hero("Lookora for owners", "Your studios.", "Manage the services, people, and hours your customers can book.")
        Button({ create = true }) { Text("Register a salon") }
        Load(model, "owned", { owned() }) { salons ->
            if (salons.isEmpty()) Empty("No salons registered", "Register your salon to set up services and working hours.")
            salons.forEach { salon ->
                Panel {
                    Text(salon.name, style = MaterialTheme.typography.titleLarge)
                    Text("${salon.city} · ${label(salon.verificationStatus)}")
                    TextButton({ open(salon.id) }) { Text("Manage salon") }
                }
            }
        }
    }
    if (create) SalonEditor(model, null, { create = false }) { salon -> create = false; open(salon.id) }
}

@Composable
internal fun Studio(model: LookoraModel, id: String, back: () -> Unit) {
    var section by rememberSaveable(id) { mutableStateOf("Services") }
    var editProfile by rememberSaveable { mutableStateOf(false) }
    var studioDialog by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var day by rememberSaveable { mutableStateOf(1) }
    Page {
        Heading("Manage salon", back = back)
        Load(model, id, { ownedDetails(id) }) { details ->
            val salon = details.salon
            Hero(label(salon.verificationStatus), salon.name, "${salon.address}, ${salon.city}")
            OutlinedButton({ editProfile = true }) { Text("Edit salon profile") }
            if (editProfile) SalonEditor(model, salon, { editProfile = false }) { editProfile = false; model.invalidate() }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Services", "Staff", "Working hours").forEach { choice ->
                    FilterChip(section == choice, { section = choice }, { Text(choice) })
                }
            }
            when (section) {
                "Services" -> {
                    Button({ selectedId = null; studioDialog = "service" }) { Text("Add service") }
                    if (details.services.isEmpty()) Empty("No services yet", "Add the first service and set its price and duration.")
                    details.services.forEach { service ->
                        Panel {
                            Text(service.name, style = MaterialTheme.typography.titleMedium)
                            Text("${money(service.priceMinor.toLong(), salon.currency)} · ${service.durationMinutes} min · ${if (service.active) "Active" else "Inactive"}")
                            TextButton({ selectedId = service.id; studioDialog = "service" }) { Text("Edit service") }
                        }
                    }
                }
                "Staff" -> {
                    Button({ selectedId = null; studioDialog = "staff" }) { Text("Add staff member") }
                    if (details.staff.isEmpty()) Empty("No staff members", "Add a staff member and assign the services they provide.")
                    details.staff.forEach { member ->
                        Panel {
                            Text(member.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(details.services.filter { it.id in member.serviceIds }.joinToString { it.name }.ifBlank { "No assigned services" })
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton({ selectedId = member.id; studioDialog = "staff" }) { Text("Edit staff") }
                                TextButton({ selectedId = member.id; studioDialog = "availability" }) { Text("Availability") }
                            }
                        }
                    }
                }
                else -> DayOfWeek.entries.forEach { weekday ->
                    val hours = details.hours.find { it.weekday == weekday.value }
                    Panel {
                        Text(weekday.getDisplayName(TextStyle.FULL, Locale.getDefault()), style = MaterialTheme.typography.titleMedium)
                        Text(hours?.let { "${it.opensAt.take(5)} to ${it.closesAt.take(5)}" } ?: "Closed")
                        TextButton({ day = weekday.value; studioDialog = "hours" }) { Text("Edit hours") }
                    }
                }
            }
            val close = { studioDialog = null }
            when (studioDialog) {
                "service" -> ServiceEditor(model, salon, details.services.find { it.id == selectedId }, close)
                "staff" -> StaffEditor(model, details, details.staff.find { it.id == selectedId }, close)
                "hours" -> HoursEditor(model, id, day, details.hours.find { it.weekday == day }, close)
                "availability" -> details.staff.find { it.id == selectedId }?.let { AvailabilityEditor(model, salon, it, close) }
            }
        }
    }
}

@Composable
private fun SalonEditor(model: LookoraModel, salon: Salon?, close: () -> Unit, saved: (Salon) -> Unit) {
    var name by rememberSaveable { mutableStateOf(salon?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(salon?.description.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(salon?.address.orEmpty()) }
    var city by rememberSaveable { mutableStateOf(salon?.city.orEmpty()) }
    var timezone by rememberSaveable { mutableStateOf(salon?.timezone ?: ZoneId.systemDefault().id) }
    var currency by rememberSaveable { mutableStateOf(salon?.currency ?: "INR") }
    var latitude by rememberSaveable { mutableStateOf(salon?.latitude?.toString().orEmpty()) }
    var longitude by rememberSaveable { mutableStateOf(salon?.longitude?.toString().orEmpty()) }
    val lat = latitude.toDoubleOrNull()
    val lng = longitude.toDoubleOrNull()
    val coordinatesValid = (latitude.isBlank() && longitude.isBlank()) || (lat != null && lng != null &&
        lat in -90.0..90.0 && lng in -180.0..180.0)
    val valid = name.isNotBlank() && address.isNotBlank() && city.isNotBlank() && coordinatesValid &&
        runCatching { ZoneId.of(timezone.trim()); Currency.getInstance(currency.uppercase(Locale.ROOT)) }.isSuccess
    Editor(if (salon == null) "Register salon" else "Edit salon", close, {
        model.action(if (salon == null) "Salon submitted for verification" else "Salon profile saved", after = saved) {
            saveSalon(salon?.id, SalonForm(name.trim(), description.trim(), address.trim(), city.trim(),
                lat, lng, timezone.trim(), currency.uppercase(Locale.ROOT)))
        }
    }, canSave = valid) {
        Field(name, { name = it }, "Salon name")
        Field(description, { description = it }, "Description", multiline = true)
        Field(address, { address = it }, "Street address")
        Field(city, { city = it }, "City")
        Field(timezone, { timezone = it }, "Time zone, e.g. Asia/Kolkata")
        Field(currency, { currency = it }, "Currency code, e.g. INR")
        Field(latitude, { latitude = it }, "Latitude (optional)")
        Field(longitude, { longitude = it }, "Longitude (optional)")
    }
}

@Composable
private fun ServiceEditor(model: LookoraModel, salon: Salon, service: Service?, close: () -> Unit) {
    val decimals = Currency.getInstance(salon.currency).defaultFractionDigits.coerceAtLeast(0)
    var name by rememberSaveable { mutableStateOf(service?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(service?.description.orEmpty()) }
    var price by rememberSaveable { mutableStateOf(service?.priceMinor?.let { BigDecimal.valueOf(it.toLong(), decimals).toPlainString() }.orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(service?.durationMinutes?.toString() ?: "30") }
    var category by rememberSaveable { mutableStateOf(service?.categoryId) }
    var active by rememberSaveable { mutableStateOf(service?.active ?: true) }
    val minor = runCatching { price.toBigDecimal().movePointRight(decimals).intValueExact() }.getOrNull()
    val minutes = duration.toIntOrNull()
    val selected = category
    Editor(if (service == null) "Add service" else "Edit service", close, {
        if (selected != null && minor != null && minutes != null) {
            model.action("Service saved", after = { close(); model.invalidate() }) {
                saveService(salon.id, service?.id, ServiceForm(selected, name.trim(), description.trim(), minor, minutes, active))
            }
        }
    }, canSave = selected != null && name.isNotBlank() && minor != null && minor >= 0 && minutes != null && minutes in 5..720) {
        Field(name, { name = it }, "Service name")
        Field(description, { description = it }, "Description", multiline = true)
        Field(price, { price = it }, "Price in ${salon.currency}", KeyboardType.Decimal)
        Field(duration, { duration = it }, "Duration in minutes", KeyboardType.Number)
        Text("Category", fontWeight = FontWeight.SemiBold)
        Load(model, "owner-categories", { categories() }) { categories ->
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                categories.forEach { item -> FilterChip(selected == item.id, { category = item.id }, { Text(item.name) }) }
            }
        }
        FilterChip(active, { active = !active }, { Text(if (active) "Active" else "Inactive") })
    }
}

@Composable
private fun StaffEditor(model: LookoraModel, details: Details, staff: Staff?, close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(staff?.displayName.orEmpty()) }
    var active by rememberSaveable { mutableStateOf(staff?.active ?: true) }
    var assigned by rememberSaveable { mutableStateOf<List<String>>(ArrayList(staff?.serviceIds.orEmpty())) }
    Editor(if (staff == null) "Add staff member" else "Edit staff member", close, {
        model.action("Staff member saved", after = { close(); model.invalidate() }) {
            saveStaff(details.salon.id, staff?.id, StaffForm(name.trim(), active, assigned.toSet()))
        }
    }, canSave = name.isNotBlank()) {
        Field(name, { name = it }, "Display name")
        FilterChip(active, { active = !active }, { Text(if (active) "Active" else "Inactive") })
        Text("Assigned services", fontWeight = FontWeight.SemiBold)
        if (details.services.isEmpty()) Text("Add a service to assign it to this staff member.")
        details.services.forEach { item ->
            FilterChip(item.id in assigned, {
                assigned = ArrayList(if (item.id in assigned) assigned - item.id else assigned + item.id)
            }, { Text(item.name) })
        }
    }
}

@Composable
private fun HoursEditor(model: LookoraModel, salon: String, day: Int, hours: Hours?, close: () -> Unit) {
    var opened by rememberSaveable { mutableStateOf(hours != null) }
    var start by rememberSaveable { mutableStateOf(hours?.opensAt?.take(5) ?: "10:00") }
    var end by rememberSaveable { mutableStateOf(hours?.closesAt?.take(5) ?: "18:00") }
    val valid = !opened || runCatching { LocalTime.parse(start).isBefore(LocalTime.parse(end)) }.getOrDefault(false)
    Editor(DayOfWeek.of(day).getDisplayName(TextStyle.FULL, Locale.getDefault()) + " hours", close, {
        model.action("Working hours saved", after = { close(); model.invalidate() }) {
            setHours(salon, day, if (opened) HoursForm(start, end) else null)
        }
    }, canSave = valid) {
        FilterChip(opened, { opened = !opened }, { Text(if (opened) "Open" else "Closed") })
        if (opened) {
            Field(start, { start = it }, "Opens (HH:mm)")
            Field(end, { end = it }, "Closes (HH:mm)")
        }
    }
}

@Composable
private fun AvailabilityEditor(model: LookoraModel, salon: Salon, staff: Staff, close: () -> Unit) {
    var start by rememberSaveable { mutableStateOf("") }
    var end by rememberSaveable { mutableStateOf("") }
    var available by rememberSaveable { mutableStateOf(false) }
    val zone = ZoneId.of(salon.timezone)
    val from = runCatching { LocalDateTime.parse(start.trim().replace(' ', 'T')).atZone(zone).toOffsetDateTime() }.getOrNull()
    val to = runCatching { LocalDateTime.parse(end.trim().replace(' ', 'T')).atZone(zone).toOffsetDateTime() }.getOrNull()
    Editor(staff.displayName + " availability", close, {
        if (from != null && to != null) model.action("Availability saved", after = {
            start = ""; end = ""; model.invalidate()
        }) { addAvailability(salon.id, staff.id, AvailabilityForm(from.toString(), to.toString(), available)) }
    }, canSave = from != null && to != null && from.isBefore(to), action = "Add window") {
        Load(model, staff.id, { availability(salon.id, staff.id) }) { windows ->
            if (windows.isEmpty()) Text("No upcoming availability exceptions.")
            windows.forEach { window ->
                Panel {
                    Text(if (window.available) "Available" else "Unavailable")
                    Text("${displayTime(window.startsAt, zone)} to ${displayTime(window.endsAt, zone)}")
                    TextButton({ model.action("Window removed", after = { model.invalidate() }) {
                        deleteAvailability(salon.id, staff.id, window.id)
                    } }) { Text("Remove window") }
                }
            }
        }
        Field(start, { start = it }, "Start (YYYY-MM-DD HH:mm)")
        Field(end, { end = it }, "End (YYYY-MM-DD HH:mm)")
        FilterChip(available, { available = !available }, { Text(if (available) "Available" else "Unavailable") })
    }
}

@Composable
private fun OwnerSalonSelector(model: LookoraModel, content: @Composable (Salon) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    Load(model, "owner-selector", { owned() }) { salons ->
        if (salons.isEmpty()) Empty("No salons registered", "Register a salon in Studios to use this view.")
        val current = salons.find { it.id == chosen } ?: salons.firstOrNull()
        if (salons.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                salons.forEach { item -> FilterChip(item.id == current?.id, { chosen = item.id }, { Text(item.name) }) }
            }
        }
        current?.let { content(it) }
    }
}

@Composable
internal fun OwnerAppointments(model: LookoraModel) {
    Page {
        Heading("Salon bookings")
        OwnerSalonSelector(model) { salon ->
            var offset by rememberSaveable(salon.id) { mutableStateOf(0) }
            Load(model, salon.id to offset, { ownerVisits(salon.id, offset) }) { bookings ->
                if (bookings.isEmpty()) Empty("No bookings", "New appointments will be listed for this salon.")
                bookings.forEach { visit -> androidx.compose.runtime.key(visit.id) {
                    var change by rememberSaveable { mutableStateOf<String?>(null) }
                    VisitCard(visit) {
                        if (visit.status == "CONFIRMED") {
                            TextButton({ change = "CANCELLED" }) { Text("Cancel appointment") }
                            if (!OffsetDateTime.parse(visit.endsAt).isAfter(OffsetDateTime.now())) {
                                TextButton({ change = "COMPLETED" }) { Text("Mark completed") }
                                TextButton({ change = "NO_SHOW" }) { Text("Mark no-show") }
                            }
                        }
                    }
                    change?.let { next ->
                        Editor("Update appointment", { change = null }, {
                            model.action("Booking updated", after = { change = null; model.invalidate() }) { status(visit.id, next) }
                        }, action = "Update status") { Text("Set this appointment to ${label(next).lowercase()}.") }
                    }
                } }
                Pages(offset, 50, bookings.size == 50) { offset = it }
            }
        }
    }
}

@Composable
internal fun OwnerInsights(model: LookoraModel) {
    Page {
        Heading("Salon insights")
        OwnerSalonSelector(model) { salon ->
            Load(model, salon.id, { overview(salon.id) }) { summary ->
                Hero(salon.name, "${summary.upcoming} upcoming", "${summary.completed} completed · ${summary.cancelled} cancelled")
                Heading("Completed booking value", "Totals group services by the currency recorded at booking.")
                if (summary.revenue.isEmpty()) Empty("No completed visits", "Completed appointments will appear in this summary.")
                summary.revenue.forEach { total ->
                    Panel {
                        Text(money(total.bookedValueMinor, total.currency), style = MaterialTheme.typography.headlineSmall)
                        Text("${total.completedBookings} completed visits")
                    }
                }
            }
        }
    }
}
