package com.lookora.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lookora.app.LookoraModel
import com.lookora.app.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private data class Filters(val text: String, val city: String, val category: String?, val coords: Pair<Double, Double>?)

@Composable
internal fun Explore(model: LookoraModel, profile: Profile, open: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var near by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var filter by remember { mutableStateOf(Filters("", "", null, null)) }
    var offset by rememberSaveable { mutableStateOf(0) }
    val context = LocalContext.current
    val location = {
        approximateLocation(context) { result ->
            if (result == null) model.notice("Location is unavailable. You can still search by city.")
            else {
                val coordinates = result.latitude to result.longitude
                near = coordinates
                filter = Filters(text.trim(), city.trim(), category, coordinates)
                offset = 0
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) location() else model.notice("Location permission was declined. Search by city to find salons.")
    }
    Page {
        Hero("Lookora", "Find your\nnext look.", "Welcome, ${profile.displayName}. Discover verified salons and studios.")
        Field(text, { text = it }, "Salon or service")
        Field(city, { city = it }, "City")
        Load(model, "categories", { categories() }) { categories ->
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(category == null, { category = null }, { Text("All services") })
                categories.forEach { item ->
                    FilterChip(category == item.id, { category = item.id }, { Text(item.name) })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ filter = Filters(text.trim(), city.trim(), category, near); offset = 0 }) { Text("Search") }
            OutlinedButton({
                if (near != null) {
                    near = null; filter = Filters(text.trim(), city.trim(), category, null); offset = 0
                } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    location()
                } else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }) { Text(if (near == null) "Near me" else "Clear location") }
        }
        Heading("Explore salons")
        Load(model, filter to offset, { discover(filter.text, filter.city, filter.category, filter.coords, offset) }) { results ->
            if (results.isEmpty()) Empty("No salons found", "Try another service, city, or category.")
            results.forEach { result -> SalonCard(result.salon, result.distanceKm) { open(result.salon.id) } }
            Pages(offset, 30, results.size == 30) { offset = it }
        }
    }
}

@Composable
internal fun Saved(model: LookoraModel, open: (String) -> Unit) {
    Page {
        Heading("Saved salons")
        Load(model, "saved", { favorites() }) { salons ->
            if (salons.isEmpty()) Empty("No saved salons", "Save a salon from its detail page to find it here.")
            salons.forEach { salon -> SalonCard(salon, null) { open(salon.id) } }
        }
    }
}

@Composable
internal fun SalonCard(salon: Salon, distance: Double? = null, open: () -> Unit) = Panel {
    Text(salon.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    Text(listOfNotNull(salon.city, distance?.let { String.format(Locale.getDefault(), "%.1f km away", it) }).joinToString(" · "))
    if (salon.description.isNotBlank()) Text(salon.description, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
    TextButton(open) { Text("View salon") }
}

@Composable
internal fun SalonDetail(model: LookoraModel, id: String, back: () -> Unit) {
    Page {
        Heading("Salon details", back = back)
        Load(model, id, { details(id) }) { data ->
            var service by rememberSaveable(id) { mutableStateOf<String?>(null) }
            var staff by rememberSaveable(id) { mutableStateOf<String?>(null) }
            val salon = data.salon
            Hero(salon.city, salon.name, salon.address)
            if (salon.description.isNotBlank()) Text(salon.description)
            Load(model, "favorite-" + id, { favorites().any { it.id == id } }) { saved ->
                OutlinedButton({ model.action(if (saved) "Removed from saved salons" else "Salon saved",
                    after = { model.invalidate() }) { favorite(id, !saved) } }) {
                    Text(if (saved) "Remove from saved" else "Save salon")
                }
            }
            Heading("Services")
            if (data.services.isEmpty()) Empty("No services listed", "Check back when this salon publishes its services.")
            data.services.forEach { option ->
                Panel {
                    Text(option.name, style = MaterialTheme.typography.titleMedium)
                    if (option.description.isNotBlank()) Text(option.description)
                    Text("${money(option.priceMinor.toLong(), salon.currency)} · ${option.durationMinutes} min")
                    FilterChip(service == option.id, { service = option.id; staff = null },
                        { Text(if (service == option.id) "Selected" else "Select service") })
                }
            }
            val selected = service
            if (selected != null) {
                Heading("Choose a staff member")
                val eligible = data.staff.filter { selected in it.serviceIds }
                if (eligible.isEmpty()) Empty("No staff available", "Choose another service to check availability.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    eligible.forEach { person -> FilterChip(staff == person.id, { staff = person.id }, { Text(person.displayName) }) }
                }
                staff?.let { member ->
                    SlotSelection(model, salon.id, selected, member, ZoneId.of(salon.timezone)) { slot, quote ->
                        model.action("Appointment confirmed", after = { model.invalidate() }) {
                            book(BookingForm(salon.id, selected, member, slot.startsAt, quote.priceMinor, quote.currency, true))
                        }
                    }
                }
            }
            if (data.reviews.isNotEmpty()) Heading("Customer reviews")
            data.reviews.forEach { review ->
                Panel { Text("${review.rating} out of 5", fontWeight = FontWeight.SemiBold); if (review.body.isNotBlank()) Text(review.body) }
            }
        }
    }
}

@Composable
internal fun Visits(model: LookoraModel) {
    var offset by rememberSaveable { mutableStateOf(0) }
    Page {
        Heading("Your visits")
        Load(model, offset, { visits(offset) }) { list ->
            if (list.isEmpty()) Empty("No appointments", "Booked visits will appear here.")
            list.forEach { entry -> androidx.compose.runtime.key(entry.id) { CustomerVisit(model, entry) } }
            Pages(offset, 50, list.size == 50) { offset = it }
        }
    }
}

@Composable
private fun CustomerVisit(model: LookoraModel, visit: Appointment) {
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    var rating by rememberSaveable { mutableStateOf(5) }
    var text by rememberSaveable { mutableStateOf("") }
    val upcoming = visit.status == "CONFIRMED" && OffsetDateTime.parse(visit.startsAt).isAfter(OffsetDateTime.now())
    VisitCard(visit) {
        if (upcoming) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ panel = "reschedule" }) { Text("Reschedule") }
                TextButton({ panel = "cancel" }) { Text("Cancel booking") }
            }
        }
        if (visit.status == "COMPLETED") TextButton({ text = ""; panel = "review" }) { Text("Leave a review") }
        TextButton({ text = ""; panel = "complaint" }) { Text("Report an issue") }
    }
    when (panel) {
        "cancel" -> Editor("Cancel appointment?", { panel = null }, {
            model.action("Appointment cancelled", after = { panel = null; model.invalidate() }) { cancel(visit.id) }
        }, action = "Cancel appointment") { Text("This releases the reserved time at ${visit.salonName}.") }
        "reschedule" -> Load(model, "reschedule-${visit.id}", { details(visit.salonId) }) { data ->
            Panel {
                Heading("Choose a new time")
                TextButton({ panel = null }) { Text("Keep this appointment") }
                SlotSelection(model, visit.salonId, visit.serviceId, visit.staffId, ZoneId.of(data.salon.timezone),
                    booking = visit.id, action = "Confirm new time") { slot, _ ->
                    model.action("New time confirmed", after = { panel = null; model.invalidate() }) {
                        reschedule(visit.id, RescheduleForm(slot.startsAt, true))
                    }
                }
            }
        }
        "review" -> Editor("Review your visit", { panel = null }, {
            model.action("Review submitted", after = { panel = null }) { review(visit.id, ReviewForm(rating, text.trim())) }
        }, action = "Submit review") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..5).forEach { score -> FilterChip(rating == score, { rating = score }, { Text("$score") }) }
            }
            Field(text, { text = it }, "Comments (optional)", multiline = true)
        }
        "complaint" -> Editor("Report an issue", { panel = null }, {
            model.action("Report submitted", after = { panel = null }) { complain(visit.id, ComplaintForm(text.trim())) }
        }, canSave = text.isNotBlank(), action = "Submit report") {
            Field(text, { text = it }, "What happened?", multiline = true)
        }
    }
}

@Composable
internal fun VisitCard(visit: Appointment, actions: @Composable () -> Unit) = Panel {
    Text(visit.serviceName, style = MaterialTheme.typography.titleLarge)
    Text("${visit.salonName} · ${visit.staffName}")
    Text("${displayTime(visit.startsAt)} · ${money(visit.priceMinor, visit.currency)}")
    Text(label(visit.status), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
    actions()
}

@Composable
private fun SlotSelection(
    model: LookoraModel, salon: String, service: String, staff: String, zone: ZoneId,
    booking: String? = null, action: String = "Confirm booking", confirm: (Slot, Quote) -> Unit,
) {
    val today = LocalDate.now(zone)
    var dateText by rememberSaveable(salon, service, staff) { mutableStateOf(today.toString()) }
    var selected by rememberSaveable(salon, service, staff, dateText) { mutableStateOf<String?>(null) }
    var showCalendar by rememberSaveable { mutableStateOf(false) }
    var showConfirm by rememberSaveable { mutableStateOf(false) }
    val date = LocalDate.parse(dateText)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ showCalendar = true }) { Text(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) }
        TextButton({ selected = null; model.invalidate() }) { Text("Refresh times") }
    }
    if (showCalendar) Calendar(date, today, today.plusDays(90), { showCalendar = false }) {
        dateText = it.toString()
        showCalendar = false
    }
    Load(model, listOf(salon, service, staff, booking, dateText), {
        if (booking == null) slots(salon, service, staff, dateText) else rescheduleSlots(booking, dateText)
    }) { quote ->
        if (quote.slots.isEmpty()) Empty("No times available", "Choose another date or staff member.")
        quote.slots.chunked(3).forEach { row ->
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { slot ->
                    FilterChip(selected == slot.startsAt, {
                        selected = slot.startsAt
                        showConfirm = true
                    }, {
                        Text(OffsetDateTime.parse(slot.startsAt).atZoneSameInstant(zone)
                            .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))
                    })
                }
            }
        }
        val chosen = quote.slots.find { selected == it.startsAt }
        if (chosen != null && showConfirm) {
            Editor("Review appointment", { showConfirm = false }, {
                showConfirm = false
                confirm(chosen, quote)
            }, action = action) {
                Text("${quote.serviceName} with ${quote.staffName}")
                Text(quote.salonName)
                Text(displayTime(chosen.startsAt, zone))
                Text(money(quote.priceMinor.toLong(), quote.currency), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Calendar(value: LocalDate, min: LocalDate, max: LocalDate, dismiss: () -> Unit, select: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = value.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                Instant.ofEpochMilli(utcTimeMillis).atOffset(ZoneOffset.UTC).toLocalDate() in min..max
        })
    DatePickerDialog(
        onDismissRequest = dismiss,
        confirmButton = { TextButton({
            state.selectedDateMillis?.let { select(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) }
        }, enabled = state.selectedDateMillis != null) { Text("Choose date") } },
        dismissButton = { TextButton(dismiss) { Text("Back") } },
    ) { DatePicker(state) }
}

@Composable
internal fun Pages(offset: Int, size: Int, next: Boolean, select: (Int) -> Unit) {
    if (offset > 0 || next) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ select((offset - size).coerceAtLeast(0)) }, enabled = offset > 0) { Text("Previous") }
        TextButton({ select(offset + size) }, enabled = next) { Text("Next") }
    }
}

@Composable
internal fun Assistant(model: LookoraModel, open: (String) -> Unit) {
    var language by rememberSaveable { mutableStateOf("en") }
    var prompt by rememberSaveable { mutableStateOf("") }
    var conversation by remember { mutableStateOf(listOf<AssistantTurn>()) }
    var suggestions by remember { mutableStateOf(listOf<SalonResult>()) }
    var offers by remember { mutableStateOf(listOf<AssistantOffer>()) }
    var chosen by remember { mutableStateOf<AssistantOffer?>(null) }
    var fallback by remember { mutableStateOf(false) }
    Page {
        Hero("Lookora assistant", "Find a service.", "Ask in English or Hindi. Review salon details and choose a time before booking.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(language == "en", { language = "en" }, { Text("English") })
            FilterChip(language == "hi", { language = "hi" }, { Text("हिन्दी") })
        }
        conversation.forEach { turn ->
            Panel { Text(if (turn.role == "user") "You" else "Lookora", fontWeight = FontWeight.SemiBold); Text(turn.text) }
        }
        Field(prompt, { prompt = it }, "Message", multiline = true)
        Button(onClick = {
            val message = prompt.trim()
            val history = conversation.takeLast(6)
            model.action(after = { reply: AssistantReply ->
                conversation = (conversation + AssistantTurn("user", message) + AssistantTurn("assistant", reply.message)).takeLast(12)
                suggestions = reply.salons
                offers = reply.offers
                fallback = reply.fallback
                prompt = ""
            }) { assistant(AssistantForm(message, language, history)) }
        }, enabled = prompt.isNotBlank() && prompt.length <= 500) { Text("Send") }
        if (fallback) Text(if (language == "hi") "सैलून सूची से खोज" else "Catalog search", style = MaterialTheme.typography.labelMedium)
        offers.forEach { offer ->
            Panel {
                Text(offer.serviceName, style = MaterialTheme.typography.titleLarge)
                Text("${offer.salonName} · ${money(offer.priceMinor.toLong(), offer.currency)}")
                if (offer.startsAt != null && offer.staffId != null) {
                    Text("${displayTime(offer.startsAt)} · ${offer.staffName.orEmpty()}")
                    TextButton({ chosen = offer }) { Text("Review appointment") }
                }
            }
        }
        suggestions.forEach { result -> SalonCard(result.salon, result.distanceKm) { open(result.salon.id) } }
    }
    chosen?.let { offer ->
        val staff = offer.staffId
        val start = offer.startsAt
        if (staff != null && start != null) {
            Editor("Review appointment", { chosen = null }, {
                model.action("Appointment confirmed", after = {
                    chosen = null
                    offers = offers.filter { it != offer }
                    model.invalidate()
                }) {
                    book(BookingForm(offer.salonId, offer.serviceId, staff, start, offer.priceMinor, offer.currency, true))
                }
            }, action = "Confirm booking") {
                Text("${offer.serviceName} with ${offer.staffName.orEmpty()}")
                Text(offer.salonName)
                Text(displayTime(start))
                Text(money(offer.priceMinor.toLong(), offer.currency), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

internal fun displayTime(value: String, zone: ZoneId = ZoneId.systemDefault()): String =
    OffsetDateTime.parse(value).atZoneSameInstant(zone).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))

private fun approximateLocation(context: Context, next: (Location?) -> Unit) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        next(null)
        return
    }
    val manager = context.getSystemService(LocationManager::class.java)
    try {
        val provider = if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) LocationManager.NETWORK_PROVIDER
            else if (Build.VERSION.SDK_INT >= 31 && manager.isProviderEnabled(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER
            else null
        if (provider == null) next(null)
        else if (Build.VERSION.SDK_INT >= 30) {
            manager.getCurrentLocation(provider, CancellationSignal(), ContextCompat.getMainExecutor(context)) { next(it) }
        } else next(manager.getLastKnownLocation(provider))
    } catch (_: SecurityException) {
        next(null)
    } catch (_: IllegalArgumentException) {
        next(null)
    }
}
