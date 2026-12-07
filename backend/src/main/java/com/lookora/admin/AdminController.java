package com.lookora.admin;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.lookora.auth.Role;
import com.lookora.booking.BookingModels.Appointment;
import com.lookora.booking.BookingModels.StatusInput;
import com.lookora.booking.BookingService;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/admin")
@SecurityRequirement(name = "bearerAuth")
class AdminController {
    enum Verification { PENDING, VERIFIED, REJECTED, SUSPENDED }
    enum ComplaintStatus { OPEN, RESOLVED }
    record VerificationInput(@NotNull Verification status) {}
    record EnabledInput(@NotNull Boolean enabled) {}
    record ReviewInput(@NotNull Boolean hidden) {}
    record ComplaintInput(@NotNull ComplaintStatus status) {}
    record Day(LocalDate date, long bookings) {}
    record Overview(long users, long verifiedSalons, long pendingSalons, long bookings, long openComplaints, List<Day> daily) {}
    record User(UUID id, String displayName, String email, Role role, boolean enabled, OffsetDateTime createdAt) {}
    record Salon(UUID id, String name, String ownerName, String city, Verification status) {}
    record Review(UUID id, String salonName, int rating, String body, boolean hidden, OffsetDateTime createdAt) {}
    record Complaint(UUID id, UUID bookingId, String salonName, String body, ComplaintStatus status, OffsetDateTime createdAt) {}

    private final JdbcTemplate sql;
    private final BookingService bookings;

    AdminController(JdbcTemplate sql, BookingService bookings) {
        this.sql = sql;
        this.bookings = bookings;
    }

    @GetMapping("/overview")
    Overview overview() {
        List<Day> days = sql.query("""
                WITH dates AS (
                    SELECT (timezone('UTC', now())::date - series.day_offset) AS day
                    FROM generate_series(0, 13) AS series(day_offset)
                )
                SELECT d.day, count(b.id) AS bookings FROM dates d
                    LEFT JOIN bookings b ON timezone('UTC', b.created_at)::date = d.day
                GROUP BY d.day ORDER BY d.day
                """, (row, n) -> new Day(row.getObject("day", LocalDate.class), row.getLong("bookings")));
        return sql.queryForObject("""
                SELECT (SELECT count(*) FROM users) AS users,
                    (SELECT count(*) FROM salons WHERE verification_status = 'VERIFIED') AS verified,
                    (SELECT count(*) FROM salons WHERE verification_status = 'PENDING') AS pending,
                    (SELECT count(*) FROM bookings) AS bookings,
                    (SELECT count(*) FROM complaints WHERE status = 'OPEN') AS complaints
                """, (row, n) -> new Overview(row.getLong("users"), row.getLong("verified"), row.getLong("pending"),
                row.getLong("bookings"), row.getLong("complaints"), days));
    }

    @GetMapping("/users")
    List<User> users(@RequestParam(defaultValue = "") @Size(max = 150) String q,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset) {
        return sql.query("""
                SELECT id, display_name, email, role_code, enabled, created_at FROM users
                WHERE position(lower(?) in lower(email || ' ' || display_name)) > 0 OR ? = ''
                ORDER BY created_at DESC, id LIMIT 50 OFFSET ?
                """, (row, n) -> new User(row.getObject("id", UUID.class), row.getString("display_name"),
                row.getString("email"), Role.valueOf(row.getString("role_code")), row.getBoolean("enabled"),
                row.getObject("created_at", OffsetDateTime.class)), q.strip(), q.strip(), offset);
    }

    @PatchMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setEnabled(@PathVariable UUID id, @Valid @RequestBody EnabledInput input) {
        changed(sql.update("UPDATE users SET enabled = ? WHERE id = ? AND role_code <> 'ADMIN'", input.enabled(), id));
    }

    @GetMapping("/salons")
    List<Salon> salons(@RequestParam(required = false) Verification status,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset) {
        String filter = status == null ? "" : status.name();
        return sql.query("""
                SELECT s.id, s.name, s.city, s.verification_status, u.display_name
                FROM salons s JOIN users u ON u.id = s.owner_id
                WHERE ? = '' OR s.verification_status = ?
                ORDER BY (s.verification_status = 'PENDING') DESC, lower(s.name), s.id LIMIT 50 OFFSET ?
                """, (row, n) -> new Salon(row.getObject("id", UUID.class), row.getString("name"),
                row.getString("display_name"), row.getString("city"), Verification.valueOf(row.getString("verification_status"))),
                filter, filter, offset);
    }

    @PatchMapping("/salons/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verification(@PathVariable UUID id, @Valid @RequestBody VerificationInput input) {
        changed(sql.update("UPDATE salons SET verification_status = ? WHERE id = ?", input.status().name(), id));
    }

    @GetMapping("/bookings")
    List<Appointment> appointments(@RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset) {
        return bookings.adminBookings(offset);
    }

    @PatchMapping("/bookings/{id}")
    Appointment appointment(@PathVariable UUID id, @Valid @RequestBody StatusInput input) {
        return bookings.adminStatus(id, input.status());
    }

    @GetMapping("/reviews")
    List<Review> reviews(@RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset) {
        return sql.query("""
                SELECT r.*, s.name FROM reviews r JOIN bookings b ON b.id = r.booking_id
                JOIN salons s ON s.id = b.salon_id ORDER BY r.created_at DESC, r.id LIMIT 50 OFFSET ?
                """, (row, n) -> new Review(row.getObject("id", UUID.class), row.getString("name"), row.getInt("rating"),
                row.getString("body"), row.getBoolean("hidden"), row.getObject("created_at", OffsetDateTime.class)), offset);
    }

    @PatchMapping("/reviews/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void review(@PathVariable UUID id, @Valid @RequestBody ReviewInput input) {
        changed(sql.update("UPDATE reviews SET hidden = ? WHERE id = ?", input.hidden(), id));
    }

    @GetMapping("/complaints")
    List<Complaint> complaints(@RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset) {
        return sql.query("""
                SELECT c.*, s.name FROM complaints c JOIN bookings b ON b.id = c.booking_id
                JOIN salons s ON s.id = b.salon_id
                ORDER BY (c.status = 'OPEN') DESC, c.created_at DESC, c.id LIMIT 50 OFFSET ?
                """, (row, n) -> new Complaint(row.getObject("id", UUID.class), row.getObject("booking_id", UUID.class),
                row.getString("name"), row.getString("body"), ComplaintStatus.valueOf(row.getString("status")),
                row.getObject("created_at", OffsetDateTime.class)), offset);
    }

    @PatchMapping("/complaints/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void complaint(@PathVariable UUID id, @Valid @RequestBody ComplaintInput input) {
        changed(sql.update("UPDATE complaints SET status = ? WHERE id = ?", input.status().name(), id));
    }

    private static void changed(int count) {
        if (count != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Manageable record not found");
        }
    }
}
