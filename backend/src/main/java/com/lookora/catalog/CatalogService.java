package com.lookora.catalog;

import static com.lookora.catalog.CatalogModels.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CatalogService {
    private static final RowMapper<Salon> SALON = (row, n) -> salon(row);
    private static final RowMapper<Service> SERVICE = (row, n) -> new Service(
            row.getObject("id", UUID.class), row.getObject("category_id", UUID.class), row.getString("name"),
            row.getString("description"), row.getInt("price_minor"), row.getInt("duration_minutes"), row.getBoolean("active"));
    private static final String STAFF = """
            SELECT t.*, ARRAY(SELECT x.service_id FROM staff_services x WHERE x.staff_id = t.id ORDER BY x.service_id) AS service_ids
            FROM staff t WHERE t.salon_id = ?
            """;
    private static final RowMapper<Staff> TEAM = (row, n) -> new Staff(row.getObject("id", UUID.class),
            row.getString("display_name"), row.getBoolean("active"),
            Set.copyOf(Arrays.asList((UUID[]) row.getArray("service_ids").getArray())));
    private static final RowMapper<Availability> AVAILABILITY = (row, n) -> new Availability(
            row.getObject("id", UUID.class), row.getObject("starts_at", OffsetDateTime.class),
            row.getObject("ends_at", OffsetDateTime.class), row.getBoolean("available"));
    private final JdbcTemplate sql;
    private final NamedParameterJdbcTemplate named;

    CatalogService(JdbcTemplate sql, NamedParameterJdbcTemplate named) {
        this.sql = sql;
        this.named = named;
    }

    public List<Category> categories() {
        return sql.query("SELECT id, name FROM categories ORDER BY name",
                (row, n) -> new Category(row.getObject("id", UUID.class), row.getString("name")));
    }

    public String cityIn(String text) {
        return sql.query("""
                SELECT DISTINCT city FROM salons WHERE verification_status = 'VERIFIED'
                    AND (lower(?) = lower(city) OR position(' ' || lower(city) || ' ' in ' ' || lower(?) || ' ') > 0)
                ORDER BY city
                """, (row, n) -> row.getString("city"), text, text).stream()
                .max(java.util.Comparator.comparingInt(String::length)).orElse("");
    }

    public List<Result> discover(String query, String city, UUID category,
            Double latitude, Double longitude, double radiusKm, int offset, int limit) {
        validateCoordinates(latitude, longitude);
        var params = new MapSqlParameterSource().addValue("query", query.strip()).addValue("city", city.strip())
                .addValue("category", category).addValue("lat", latitude).addValue("lng", longitude)
                .addValue("radius", radiusKm).addValue("offset", offset).addValue("limit", limit);
        return named.query("""
                WITH matched AS (
                    SELECT s.*, CASE WHEN CAST(:lat AS double precision) IS NOT NULL AND s.latitude IS NOT NULL THEN
                        6371.0088 * acos(least(1.0, greatest(-1.0,
                            sin(radians(CAST(:lat AS double precision))) * sin(radians(s.latitude))
                            + cos(radians(CAST(:lat AS double precision))) * cos(radians(s.latitude))
                            * cos(radians(s.longitude) - radians(CAST(:lng AS double precision)))))) END AS distance_km
                    FROM salons s WHERE s.verification_status = 'VERIFIED'
                        AND (:city = '' OR lower(s.city) = lower(:city))
                        AND ((CAST(:category AS uuid) IS NULL AND (:query = '' OR
                              position(lower(:query) in lower(s.name || ' ' || s.description)) > 0))
                          OR EXISTS (SELECT 1 FROM services v JOIN categories c ON c.id = v.category_id
                                     WHERE v.salon_id = s.id AND v.active
                                     AND (CAST(:category AS uuid) IS NULL OR v.category_id = :category)
                                     AND (:query = '' OR position(lower(:query) in
                                          lower(v.name || ' ' || v.description || ' ' || c.name)) > 0)))
                )
                SELECT * FROM matched
                WHERE CAST(:lat AS double precision) IS NULL OR distance_km <= :radius
                ORDER BY distance_km ASC NULLS LAST, lower(name), id LIMIT :limit OFFSET :offset
                """, params, (row, n) -> new Result(salon(row), row.getObject("distance_km", Double.class)));
    }

    @Transactional(readOnly = true)
    public Details details(UUID salonId) {
        return details(requireSalon(salonId, " AND verification_status = 'VERIFIED'"), true);
    }

    public List<Salon> owned(UUID owner) {
        return sql.query("SELECT * FROM salons WHERE owner_id = ? ORDER BY name, id", SALON, owner);
    }

    @Transactional(readOnly = true)
    public Details ownedDetails(UUID owner, UUID salon) {
        return details(requireSalon(salon, " AND owner_id = ?", owner), false);
    }

    @Transactional
    public Salon saveSalon(UUID owner, UUID salon, SalonInput input) {
        validateCoordinates(input.latitude(), input.longitude());
        try {
            ZoneId.of(input.timezone());
            Currency.getInstance(input.currency());
        } catch (DateTimeException | IllegalArgumentException ex) {
            throw bad("Use an IANA time zone and an ISO currency code");
        }
        if (salon == null) {
            return sql.queryForObject("""
                    INSERT INTO salons(owner_id, name, description, address, city, latitude, longitude, timezone, currency)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING *
                    """, SALON, owner, input.name().strip(), description(input.description()), input.address().strip(),
                    input.city().strip(), input.latitude(), input.longitude(), input.timezone(), input.currency());
        }
        lockOwner(owner, salon);
        return sql.queryForObject("""
                UPDATE salons SET name = ?, description = ?, address = ?, city = ?, latitude = ?, longitude = ?,
                    timezone = ?, currency = ? WHERE id = ? RETURNING *
                """, SALON, input.name().strip(), description(input.description()), input.address().strip(),
                input.city().strip(), input.latitude(), input.longitude(), input.timezone(), input.currency(), salon);
    }

    @Transactional
    public Service saveService(UUID owner, UUID salon, UUID service, ServiceInput input) {
        lockOwner(owner, salon);
        if (!Boolean.TRUE.equals(sql.queryForObject("SELECT EXISTS (SELECT 1 FROM categories WHERE id = ?)",
                Boolean.class, input.categoryId()))) {
            throw bad("Choose an existing category");
        }
        if (service == null) {
            return sql.queryForObject("""
                    INSERT INTO services(salon_id, category_id, name, description, price_minor, duration_minutes, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING *
                    """, SERVICE, salon, input.categoryId(), input.name().strip(), description(input.description()),
                    input.priceMinor(), input.durationMinutes(), input.active());
        }
        return sql.query("""
                UPDATE services SET category_id = ?, name = ?, description = ?, price_minor = ?, duration_minutes = ?,
                    active = ? WHERE id = ? AND salon_id = ? RETURNING *
                """, SERVICE, input.categoryId(), input.name().strip(), description(input.description()),
                input.priceMinor(), input.durationMinutes(), input.active(), service, salon)
                .stream().findFirst().orElseThrow(() -> missing("Service"));
    }

    @Transactional
    public Staff saveStaff(UUID owner, UUID salon, UUID staff, StaffInput input) {
        lockOwner(owner, salon);
        List<UUID> allowed = sql.query("SELECT id FROM services WHERE salon_id = ?",
                (row, n) -> row.getObject("id", UUID.class), salon);
        if (!allowed.containsAll(input.serviceIds())) {
            throw bad("Assign services belonging to this salon");
        }
        if (staff == null) {
            staff = sql.queryForObject("INSERT INTO staff(salon_id, display_name, active) VALUES (?, ?, ?) RETURNING id",
                    UUID.class, salon, input.displayName().strip(), input.active());
        } else if (sql.update("UPDATE staff SET display_name = ?, active = ? WHERE id = ? AND salon_id = ?",
                input.displayName().strip(), input.active(), staff, salon) != 1) {
            throw missing("Staff member");
        }
        sql.update("DELETE FROM staff_services WHERE staff_id = ?", staff);
        for (UUID service : input.serviceIds()) {
            sql.update("INSERT INTO staff_services(staff_id, service_id, salon_id) VALUES (?, ?, ?)", staff, service, salon);
        }
        return new Staff(staff, input.displayName().strip(), input.active(), input.serviceIds());
    }

    @Transactional
    public Hours setHours(UUID owner, UUID salon, int weekday, HoursInput input) {
        if (!input.opensAt().isBefore(input.closesAt())) {
            throw bad("Closing time must be after opening time");
        }
        lockOwner(owner, salon);
        sql.update("""
                INSERT INTO working_hours VALUES (?, ?, ?, ?)
                ON CONFLICT (salon_id, weekday) DO UPDATE SET opens_at = excluded.opens_at, closes_at = excluded.closes_at
                """, salon, weekday, input.opensAt(), input.closesAt());
        return new Hours(weekday, input.opensAt(), input.closesAt());
    }

    @Transactional
    public void closeDay(UUID owner, UUID salon, int weekday) {
        lockOwner(owner, salon);
        sql.update("DELETE FROM working_hours WHERE salon_id = ? AND weekday = ?", salon, weekday);
    }

    public List<Availability> availability(UUID owner, UUID salon, UUID staff) {
        requireSalon(salon, " AND owner_id = ?", owner);
        requireStaff(salon, staff);
        return sql.query("""
                SELECT * FROM staff_availability WHERE staff_id = ? AND ends_at >= now() ORDER BY starts_at LIMIT 250
                """, AVAILABILITY, staff);
    }

    @Transactional
    public Availability addAvailability(UUID owner, UUID salon, UUID staff, AvailabilityInput input) {
        lockOwner(owner, salon);
        requireStaff(salon, staff);
        if (!input.startsAt().isBefore(input.endsAt())) {
            throw bad("The availability window must end after it starts");
        }
        try {
            return sql.queryForObject("""
                    INSERT INTO staff_availability(staff_id, starts_at, ends_at, available) VALUES (?, ?, ?, ?) RETURNING *
                    """, AVAILABILITY, staff, input.startsAt(), input.endsAt(), input.available());
        } catch (DataIntegrityViolationException ex) {
            if (ex.getMostSpecificCause() instanceof SQLException cause && "23P01".equals(cause.getSQLState())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Availability windows cannot overlap");
            }
            throw ex;
        }
    }

    @Transactional
    public void deleteAvailability(UUID owner, UUID salon, UUID staff, UUID window) {
        lockOwner(owner, salon);
        requireStaff(salon, staff);
        if (sql.update("DELETE FROM staff_availability WHERE staff_id = ? AND id = ?", staff, window) != 1) {
            throw missing("Availability window");
        }
    }

    public List<Salon> favorites(UUID customer) {
        return sql.query("""
                SELECT s.* FROM favorites f JOIN salons s ON s.id = f.salon_id
                WHERE f.user_id = ? AND s.verification_status = 'VERIFIED' ORDER BY s.name, s.id
                """, SALON, customer);
    }

    @Transactional
    public void favorite(UUID customer, UUID salon, boolean favorite) {
        if (favorite) {
            requireSalon(salon, " AND verification_status = 'VERIFIED'");
            sql.update("INSERT INTO favorites(user_id, salon_id) VALUES (?, ?) ON CONFLICT DO NOTHING", customer, salon);
        } else {
            sql.update("DELETE FROM favorites WHERE user_id = ? AND salon_id = ?", customer, salon);
        }
    }

    public void requireOwner(UUID owner, UUID salon) {
        requireSalon(salon, " AND owner_id = ?", owner);
    }

    private void lockOwner(UUID owner, UUID salon) {
        requireSalon(salon, " AND owner_id = ? FOR UPDATE", owner);
    }

    private Details details(Salon salon, boolean publicView) {
        String active = publicView ? " AND active" : "";
        var services = sql.query("SELECT * FROM services WHERE salon_id = ?" + active + " ORDER BY name, id", SERVICE, salon.id());
        var staff = sql.query(STAFF + active + " ORDER BY display_name, id", TEAM, salon.id());
        var hours = sql.query("SELECT * FROM working_hours WHERE salon_id = ? ORDER BY weekday", (row, n) ->
                new Hours(row.getInt("weekday"), row.getObject("opens_at", LocalTime.class),
                        row.getObject("closes_at", LocalTime.class)), salon.id());
        var reviews = sql.query("""
                SELECT r.* FROM reviews r JOIN bookings b ON b.id = r.booking_id
                WHERE b.salon_id = ? AND NOT r.hidden ORDER BY r.created_at DESC, r.id LIMIT 20
                """, (row, n) -> new Review(row.getObject("id", UUID.class), row.getInt("rating"),
                row.getString("body"), row.getObject("created_at", OffsetDateTime.class)), salon.id());
        return new Details(salon, services, staff, hours, reviews);
    }

    private Salon requireSalon(UUID salon, String clause, Object... extra) {
        Object[] args = new Object[extra.length + 1];
        args[0] = salon;
        System.arraycopy(extra, 0, args, 1, extra.length);
        return sql.query("SELECT * FROM salons WHERE id = ?" + clause, SALON, args)
                .stream().findFirst().orElseThrow(() -> missing("Salon"));
    }

    private void requireStaff(UUID salon, UUID staff) {
        if (!Boolean.TRUE.equals(sql.queryForObject("SELECT EXISTS (SELECT 1 FROM staff WHERE id = ? AND salon_id = ?)",
                Boolean.class, staff, salon))) {
            throw missing("Staff member");
        }
    }

    private static Salon salon(ResultSet row) throws SQLException {
        return new Salon(row.getObject("id", UUID.class), row.getString("name"), row.getString("description"),
                row.getString("address"), row.getString("city"), row.getObject("latitude", Double.class),
                row.getObject("longitude", Double.class), row.getString("timezone"),
                row.getString("currency"), row.getString("verification_status"));
    }

    private static String description(String value) {
        return value == null ? "" : value.strip();
    }

    private static void validateCoordinates(Double latitude, Double longitude) {
        if (latitude == null && longitude == null) {
            return;
        }
        if (latitude == null || longitude == null || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
            throw bad("Supply a valid latitude and longitude together");
        }
    }

    private static ResponseStatusException bad(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }

    private static ResponseStatusException missing(String resource) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, resource + " not found");
    }
}
