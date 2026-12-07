package com.lookora.booking;

import static com.lookora.booking.BookingModels.*;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.lookora.catalog.CatalogService;

@Service
public class BookingService {
    private record Offering(String salonName, String serviceName, String staffName, int priceMinor,
            int durationMinutes, ZoneId zone, String currency) {}
    private record WorkingDay(OffsetDateTime opensAt, OffsetDateTime closesAt) {}
    private record Window(OffsetDateTime start, OffsetDateTime end, boolean available) {
        boolean overlaps(OffsetDateTime from, OffsetDateTime to) {
            return start.isBefore(to) && end.isAfter(from);
        }

        boolean covers(OffsetDateTime from, OffsetDateTime to) {
            return !from.isBefore(start) && !to.isAfter(end);
        }
    }

    private static final String APPOINTMENTS = """
            SELECT b.*, s.name AS salon_name, t.display_name AS staff_name,
                i.service_id, i.service_name, i.price_minor
            FROM bookings b JOIN salons s ON s.id = b.salon_id JOIN staff t ON t.id = b.staff_id
            JOIN booking_items i ON i.booking_id = b.id
            """;
    private static final RowMapper<Appointment> APPOINTMENT = (row, n) -> new Appointment(
            row.getObject("id", UUID.class), row.getObject("salon_id", UUID.class), row.getString("salon_name"),
            row.getObject("staff_id", UUID.class), row.getString("staff_name"), row.getObject("service_id", UUID.class),
            row.getString("service_name"), row.getObject("starts_at", OffsetDateTime.class),
            row.getObject("ends_at", OffsetDateTime.class), Status.valueOf(row.getString("status")),
            row.getLong("price_minor"), row.getString("currency"));
    private static final int SLOT_INTERVAL = 15;

    private final JdbcTemplate sql;
    private final CatalogService catalog;

    BookingService(JdbcTemplate sql, CatalogService catalog) {
        this.sql = sql;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true)
    public Quote slots(UUID salon, UUID service, UUID staff, LocalDate date) {
        Offering offering = offering(salon, service, staff);
        return quote(salon, staff, date, offering, null);
    }

    @Transactional(readOnly = true)
    public Quote rescheduleSlots(UUID customer, UUID booking, LocalDate date) {
        Appointment current = customerBooking(customer, booking, false);
        requireUpcoming(current);
        Offering offering = offering(current.salonId(), current.serviceId(), current.staffId());
        var original = new Offering(offering.salonName(), current.serviceName(), offering.staffName(),
                Math.toIntExact(current.priceMinor()), Math.toIntExact(Duration.between(current.startsAt(), current.endsAt()).toMinutes()),
                offering.zone(), current.currency());
        return quote(current.salonId(), current.staffId(), date, original, booking);
    }

    private Quote quote(UUID salon, UUID staff, LocalDate date, Offering offering, UUID excludedBooking) {
        validateDate(date, offering.zone());
        WorkingDay day = workingDay(salon, date, offering.zone());
        List<Slot> slots = new ArrayList<>();
        if (day != null) {
            List<Window> windows = windows(staff, day);
            List<Window> appointments = appointments(staff, day, excludedBooking);
            OffsetDateTime now = OffsetDateTime.now();
            for (OffsetDateTime start = day.opensAt(); ; start = start.plusMinutes(SLOT_INTERVAL)) {
                OffsetDateTime end = start.plusMinutes(offering.durationMinutes());
                if (end.isAfter(day.closesAt())) {
                    break;
                }
                if (start.isAfter(now) && fits(start, end, windows, appointments)) {
                    slots.add(new Slot(inZone(start, offering.zone()), inZone(end, offering.zone())));
                }
            }
        }
        return new Quote(offering.salonName(), offering.serviceName(), offering.staffName(), offering.priceMinor(),
                offering.currency(), slots);
    }

    @Transactional
    public Appointment create(UUID customer, BookingInput input) {
        if (!Boolean.TRUE.equals(input.confirmed())) {
            throw bad("Confirm the appointment before booking");
        }
        lockVerifiedSalon(input.salonId());
        var offering = offering(input.salonId(), input.serviceId(), input.staffId());
        if (offering.priceMinor() != input.priceMinor() || !offering.currency().equals(input.currency())) {
            throw conflict("The price changed. Refresh and review the current price before confirming");
        }
        var end = input.startsAt().plusMinutes(offering.durationMinutes());
        validateSlot(input.salonId(), input.staffId(), offering.zone(), input.startsAt(), end, null);
        UUID booking;
        try {
            booking = sql.queryForObject("""
                    INSERT INTO bookings(customer_id, salon_id, staff_id, starts_at, ends_at, currency)
                    VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                    """, UUID.class, customer, input.salonId(), input.staffId(), input.startsAt(), end, offering.currency());
        } catch (DataIntegrityViolationException ex) {
            throw handleOverlap(ex);
        }
        sql.update("""
                INSERT INTO booking_items(booking_id, salon_id, service_id, service_name, price_minor, duration_minutes)
                VALUES (?, ?, ?, ?, ?, ?)
                """, booking, input.salonId(), input.serviceId(), offering.serviceName(),
                offering.priceMinor(), offering.durationMinutes());
        notifyCustomer(customer, booking, "Your appointment is confirmed.");
        return customerBooking(customer, booking, false);
    }

    public List<Appointment> customerBookings(UUID customer, int offset) {
        return sql.query(APPOINTMENTS + " WHERE b.customer_id = ? ORDER BY b.starts_at DESC, b.id LIMIT 50 OFFSET ?",
                APPOINTMENT, customer, offset);
    }

    public List<Appointment> ownerBookings(UUID owner, UUID salon, int offset) {
        catalog.requireOwner(owner, salon);
        return sql.query(APPOINTMENTS + " WHERE b.salon_id = ? ORDER BY b.starts_at DESC, b.id LIMIT 50 OFFSET ?",
                APPOINTMENT, salon, offset);
    }

    public List<Appointment> adminBookings(int offset) {
        return sql.query(APPOINTMENTS + " ORDER BY b.starts_at DESC, b.id LIMIT 50 OFFSET ?", APPOINTMENT, offset);
    }

    @Transactional
    public Appointment reschedule(UUID customer, UUID booking, RescheduleInput input) {
        if (!Boolean.TRUE.equals(input.confirmed())) {
            throw bad("Confirm the new appointment time");
        }
        Appointment current = customerBooking(customer, booking, true);
        requireUpcoming(current);
        lockVerifiedSalon(current.salonId());
        var offering = offering(current.salonId(), current.serviceId(), current.staffId());
        var duration = Duration.between(current.startsAt(), current.endsAt());
        var end = input.startsAt().plus(duration);
        validateSlot(current.salonId(), current.staffId(), offering.zone(), input.startsAt(), end, booking);
        try {
            sql.update("UPDATE bookings SET starts_at = ?, ends_at = ? WHERE id = ?", input.startsAt(), end, booking);
        } catch (DataIntegrityViolationException ex) {
            throw handleOverlap(ex);
        }
        notifyCustomer(customer, booking, "Your appointment time has changed.");
        return customerBooking(customer, booking, false);
    }

    @Transactional
    public Appointment cancel(UUID customer, UUID booking) {
        var current = customerBooking(customer, booking, true);
        if (current.status() == Status.CANCELLED) {
            return current;
        }
        requireUpcoming(current);
        setStatus(booking, Status.CANCELLED);
        return customerBooking(customer, booking, false);
    }

    @Transactional
    public Appointment ownerStatus(UUID owner, UUID booking, Status status) {
        var current = sql.query(APPOINTMENTS + " WHERE b.id = ? AND s.owner_id = ? FOR UPDATE OF b",
                APPOINTMENT, booking, owner).stream().findFirst().orElseThrow(BookingService::missing);
        return changeStatus(current, status);
    }

    @Transactional
    public Appointment adminStatus(UUID booking, Status status) {
        var current = sql.query(APPOINTMENTS + " WHERE b.id = ? FOR UPDATE OF b", APPOINTMENT, booking)
                .stream().findFirst().orElseThrow(BookingService::missing);
        return changeStatus(current, status);
    }

    @Transactional
    public UUID review(UUID customer, UUID booking, ReviewInput input) {
        var current = customerBooking(customer, booking, true);
        if (current.status() != Status.COMPLETED) {
            throw conflict("Only completed appointments can be reviewed");
        }
        return sql.query("""
                INSERT INTO reviews(booking_id, rating, body) VALUES (?, ?, ?)
                ON CONFLICT (booking_id) DO NOTHING RETURNING id
                """, (row, n) -> row.getObject("id", UUID.class), booking, input.rating(),
                input.body() == null ? "" : input.body().strip()).stream().findFirst()
                .orElseThrow(() -> conflict("You already reviewed this appointment"));
    }

    @Transactional
    public UUID complain(UUID customer, UUID booking, ComplaintInput input) {
        customerBooking(customer, booking, false);
        return sql.queryForObject("INSERT INTO complaints(booking_id, reporter_id, body) VALUES (?, ?, ?) RETURNING id",
                UUID.class, booking, customer, input.body().strip());
    }

    @Transactional(readOnly = true)
    public Overview overview(UUID owner, UUID salon) {
        catalog.requireOwner(owner, salon);
        List<Revenue> revenue = sql.query("""
                SELECT b.currency, count(DISTINCT b.id) AS bookings, sum(i.price_minor) AS value
                FROM bookings b JOIN booking_items i ON i.booking_id = b.id
                WHERE b.salon_id = ? AND b.status = 'COMPLETED' GROUP BY b.currency ORDER BY b.currency
                """, (row, n) -> new Revenue(row.getString("currency"), row.getLong("bookings"), row.getLong("value")), salon);
        return sql.queryForObject("""
                SELECT count(*) FILTER (WHERE status = 'CONFIRMED' AND starts_at > now()) AS upcoming,
                    count(*) FILTER (WHERE status = 'COMPLETED') AS completed,
                    count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled FROM bookings WHERE salon_id = ?
                """, (row, n) -> new Overview(row.getLong("upcoming"), row.getLong("completed"),
                row.getLong("cancelled"), revenue), salon);
    }

    private Appointment changeStatus(Appointment current, Status status) {
        if (current.status() == status) {
            return current;
        }
        if (current.status() != Status.CONFIRMED || status == Status.CONFIRMED) {
            throw conflict("Only confirmed appointments can change status");
        }
        if ((status == Status.COMPLETED || status == Status.NO_SHOW) && current.endsAt().isAfter(OffsetDateTime.now())) {
            throw conflict("The appointment has not ended");
        }
        setStatus(current.id(), status);
        return sql.queryForObject(APPOINTMENTS + " WHERE b.id = ?", APPOINTMENT, current.id());
    }

    private void setStatus(UUID booking, Status status) {
        sql.update("UPDATE bookings SET status = ? WHERE id = ?", status.name(), booking);
        sql.update("""
                INSERT INTO notifications(user_id, booking_id, message)
                SELECT customer_id, id, ? FROM bookings WHERE id = ?
                """, switch (status) {
                    case CANCELLED -> "Your appointment was cancelled.";
                    case COMPLETED -> "Your appointment is complete.";
                    case NO_SHOW -> "Your appointment was marked as a no-show.";
                    case CONFIRMED -> "Your appointment is confirmed.";
                }, booking);
    }

    private void notifyCustomer(UUID customer, UUID booking, String message) {
        sql.update("INSERT INTO notifications(user_id, booking_id, message) VALUES (?, ?, ?)", customer, booking, message);
    }

    private void requireUpcoming(Appointment current) {
        if (current.status() != Status.CONFIRMED || !current.startsAt().isAfter(OffsetDateTime.now())) {
            throw conflict("Only upcoming confirmed appointments can be changed");
        }
    }

    private Appointment customerBooking(UUID customer, UUID booking, boolean lock) {
        return sql.query(APPOINTMENTS + " WHERE b.id = ? AND b.customer_id = ?" + (lock ? " FOR UPDATE OF b" : ""),
                APPOINTMENT, booking, customer).stream().findFirst().orElseThrow(BookingService::missing);
    }

    private void lockVerifiedSalon(UUID salon) {
        if (sql.queryForList("SELECT id FROM salons WHERE id = ? AND verification_status = 'VERIFIED' FOR SHARE",
                UUID.class, salon).isEmpty()) {
            throw missing();
        }
    }

    private Offering offering(UUID salon, UUID service, UUID staff) {
        return sql.query("""
                SELECT s.name AS salon_name, v.name AS service_name, t.display_name AS staff_name,
                    v.price_minor, v.duration_minutes, s.timezone, s.currency
                FROM salons s JOIN services v ON v.salon_id = s.id
                JOIN staff_services x ON x.service_id = v.id JOIN staff t ON t.id = x.staff_id
                WHERE s.id = ? AND v.id = ? AND t.id = ? AND s.verification_status = 'VERIFIED' AND v.active AND t.active
                """, (row, n) -> new Offering(row.getString("salon_name"), row.getString("service_name"),
                row.getString("staff_name"), row.getInt("price_minor"), row.getInt("duration_minutes"),
                ZoneId.of(row.getString("timezone")), row.getString("currency")), salon, service, staff)
                .stream().findFirst().orElseThrow(BookingService::missing);
    }

    private WorkingDay workingDay(UUID salon, LocalDate date, ZoneId zone) {
        return sql.query("SELECT opens_at, closes_at FROM working_hours WHERE salon_id = ? AND weekday = ?", (row, n) ->
                new WorkingDay(date.atTime(row.getObject(1, LocalTime.class)).atZone(zone).toOffsetDateTime(),
                        date.atTime(row.getObject(2, LocalTime.class)).atZone(zone).toOffsetDateTime()),
                salon, date.getDayOfWeek().getValue()).stream().findFirst().orElse(null);
    }

    private List<Window> windows(UUID staff, WorkingDay day) {
        return sql.query("""
                SELECT starts_at, ends_at, available FROM staff_availability
                WHERE staff_id = ? AND tstzrange(starts_at, ends_at, '[)') && tstzrange(?, ?, '[)')
                """, (row, n) -> new Window(row.getObject(1, OffsetDateTime.class), row.getObject(2, OffsetDateTime.class),
                row.getBoolean(3)), staff, day.opensAt(), day.closesAt());
    }

    private List<Window> appointments(UUID staff, WorkingDay day, UUID except) {
        return sql.query("""
                SELECT starts_at, ends_at FROM bookings WHERE staff_id = ?
                    AND tstzrange(starts_at, ends_at, '[)') && tstzrange(?, ?, '[)')
                    AND status IN ('CONFIRMED', 'COMPLETED', 'NO_SHOW') AND id IS DISTINCT FROM CAST(? AS uuid)
                """, (row, n) -> new Window(row.getObject(1, OffsetDateTime.class), row.getObject(2, OffsetDateTime.class), false),
                staff, day.opensAt(), day.closesAt(), except);
    }

    private void validateSlot(UUID salon, UUID staff, ZoneId zone, OffsetDateTime start, OffsetDateTime end, UUID except) {
        var local = inZone(start, zone);
        validateDate(local.toLocalDate(), zone);
        var day = workingDay(salon, local.toLocalDate(), zone);
        if (!start.isAfter(OffsetDateTime.now()) || day == null || start.isBefore(day.opensAt())
                || end.isAfter(day.closesAt())
                || Duration.between(day.opensAt(), start).toMillis() % Duration.ofMinutes(SLOT_INTERVAL).toMillis() != 0
                || start.getNano() != day.opensAt().getNano()
                || !fits(start, end, windows(staff, day), appointments(staff, day, except))) {
            throw conflict("This appointment time is unavailable");
        }
    }

    private static boolean fits(OffsetDateTime start, OffsetDateTime end, List<Window> windows, List<Window> appointments) {
        boolean hasWorkingWindows = windows.stream().anyMatch(Window::available);
        boolean withinWorkingWindow = !hasWorkingWindows
                || windows.stream().anyMatch(window -> window.available() && window.covers(start, end));
        return withinWorkingWindow && windows.stream().noneMatch(window -> !window.available() && window.overlaps(start, end))
                && appointments.stream().noneMatch(window -> window.overlaps(start, end));
    }

    private static OffsetDateTime inZone(OffsetDateTime value, ZoneId zone) {
        return value.atZoneSameInstant(zone).toOffsetDateTime();
    }

    private static void validateDate(LocalDate date, ZoneId zone) {
        LocalDate today = LocalDate.now(zone);
        if (date.isBefore(today) || date.isAfter(today.plusDays(90))) {
            throw bad("Choose a date within the next 90 days");
        }
    }

    private static RuntimeException handleOverlap(DataIntegrityViolationException ex) {
        if (ex.getMostSpecificCause() instanceof SQLException cause && "23P01".equals(cause.getSQLState())) {
            return conflict("This appointment time is unavailable");
        }
        return ex;
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Appointment or service not found");
    }

    private static ResponseStatusException bad(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }

    private static ResponseStatusException conflict(String detail) {
        return new ResponseStatusException(HttpStatus.CONFLICT, detail);
    }
}
