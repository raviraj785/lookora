package com.lookora.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

@SpringBootTest
@AutoConfigureMockMvc
class MarketplaceIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate sql;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String key = Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
        registry.add("lookora.jwt-secret", () -> key);
        registry.add("LOOKORA_ADMIN_EMAIL", () -> "integration-admin@example.test");
        registry.add("LOOKORA_ADMIN_PASSWORD", () -> "test-password-9342");
        registry.add("GEMINI_API_KEY", () -> "");
    }

    @TestConfiguration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "lookora.test.external-db", havingValue = "false", matchIfMissing = true)
    static class Database {
        @Bean(destroyMethod = "close")
        EmbeddedPostgres postgres() throws IOException {
            return EmbeddedPostgres.start();
        }

        @Bean
        javax.sql.DataSource dataSource(EmbeddedPostgres postgres) {
            return postgres.getPostgresDatabase();
        }
    }

    @Test
    void registersLogsInRotatesAndRevokesRefreshTokens() throws Exception {
        var result = register("Avery@Example.test", "CUSTOMER").andExpect(status().isCreated())
                .andExpect(jsonPath("$.profile.email").value("avery@example.test"))
                .andReturn();
        JsonNode session = json.readTree(result.getResponse().getContentAsString());
        String access = session.path("accessToken").asText();
        String refresh = session.path("refreshToken").asText();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("CUSTOMER"));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + refresh))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/overview").header("Authorization", "Bearer " + access))
                .andExpect(status().isForbidden());
        request("login", credentials("avery@example.test", "test-password-9342")).andExpect(status().isOk());
        request("login", credentials("avery@example.test", "different-password")).andExpect(status().isUnauthorized());

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> request("refresh", refreshBody(refresh)).andReturn().getResponse());
            var second = pool.submit(() -> request("refresh", refreshBody(refresh)).andReturn().getResponse());
            var responses = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
            assertThat(responses).extracting(response -> response.getStatus()).containsExactlyInAnyOrder(200, 401);
            var winner = responses.stream().filter(response -> response.getStatus() == 200).findFirst().orElseThrow();
            String rotated = json.readTree(winner.getContentAsString()).path("refreshToken").asText();
            request("logout", refreshBody(rotated)).andExpect(status().isNoContent());
            request("refresh", refreshBody(rotated)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void rejectsAdminSelfRegistrationDuplicateEmailAndDisabledAccount() throws Exception {
        register("admin@example.test", "ADMIN").andExpect(status().isBadRequest());
        var result = register("owner@example.test", "SALON_OWNER").andExpect(status().isCreated()).andReturn();
        register("OWNER@EXAMPLE.TEST", "CUSTOMER").andExpect(status().isConflict());
        JsonNode session = json.readTree(result.getResponse().getContentAsString());
        sql.update("UPDATE users SET enabled = false WHERE email = ?", "owner@example.test");
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + session.path("accessToken").asText()))
                .andExpect(status().isUnauthorized());
        request("refresh", refreshBody(session.path("refreshToken").asText())).andExpect(status().isUnauthorized());
    }

    @Test
    void openApiDescribesBookingAndAdminAndCorsRequiresConfiguredOrigin() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Lookora API"))
                .andExpect(jsonPath("$.paths['/api/customer/bookings'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/admin/overview'].get").exists());
        mvc.perform(options("/api/admin/overview").header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Authorization"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        mvc.perform(options("/api/admin/overview").header("Origin", "https://untrusted.example")
                .header("Access-Control-Request-Method", "GET")).andExpect(status().isForbidden());
    }

    @Test
    void databaseRejectsOverlapsAndReleasesCancelledSlots() {
        UUID owner = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        UUID salon = UUID.randomUUID();
        UUID staff = UUID.randomUUID();
        sql.update("INSERT INTO users(id, role_code, email, display_name, password_hash) VALUES (?, ?, ?, ?, ?)",
                owner, "SALON_OWNER", "migration-owner@example.test", "Owner", "unused");
        sql.update("INSERT INTO users(id, role_code, email, display_name, password_hash) VALUES (?, ?, ?, ?, ?)",
                customer, "CUSTOMER", "migration-customer@example.test", "Customer", "unused");
        sql.update("""
                INSERT INTO salons(id, owner_id, name, address, city, timezone, currency)
                VALUES (?, ?, 'Studio', '2 Example Road', 'Pune', 'Asia/Kolkata', 'INR')
                """, salon, owner);
        sql.update("INSERT INTO staff(id, salon_id, display_name) VALUES (?, ?, 'Stylist')", staff, salon);
        UUID original = UUID.randomUUID();
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
        String booking = """
                INSERT INTO bookings(id, customer_id, salon_id, staff_id, starts_at, ends_at, currency)
                VALUES (?, ?, ?, ?, ?, ?, 'INR')
                """;
        var begin = Timestamp.from(start);
        var finish = Timestamp.from(start.plusSeconds(1800));
        sql.update(booking, original, customer, salon, staff, begin, finish);
        sql.update(booking, UUID.randomUUID(), customer, salon, staff, finish, Timestamp.from(start.plusSeconds(3600)));
        assertThatThrownBy(() -> sql.update(booking, UUID.randomUUID(), customer, salon, staff, begin, finish))
                .hasRootCauseInstanceOf(org.postgresql.util.PSQLException.class)
                .rootCause().extracting(error -> ((java.sql.SQLException) error).getSQLState()).isEqualTo("23P01");
        sql.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", original);
        assertThat(sql.update(booking, UUID.randomUUID(), customer, salon, staff, begin, finish)).isEqualTo(1);
    }

    @Test
    void ownerCatalogAndCustomerBookingWorkTogether() throws Exception {
        String owner = access("catalog-owner@example.test", "SALON_OWNER");
        String otherOwner = access("different-owner@example.test", "SALON_OWNER");
        String customer = access("booking-customer@example.test", "CUSTOMER");
        String otherCustomer = access("different-customer@example.test", "CUSTOMER");
        String admin = adminAccess();
        var salonInput = json.createObjectNode().put("name", "Hibiscus Studio").put("address", "1 Park Lane")
                .put("city", "Pune").put("timezone", "Asia/Kolkata").put("currency", "INR")
                .put("latitude", 18.52).put("longitude", 73.85);
        String salon = response(authenticated(post("/api/owner/salons"), owner, salonInput)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.verificationStatus").value("PENDING"))).path("id").asText();
        String ownerSalon = "/api/owner/salons/" + salon;
        String publicSalon = "/api/catalog/salons/" + salon;
        authenticated(put(ownerSalon), otherOwner, salonInput).andExpect(status().isNotFound());
        mvc.perform(get(publicSalon)).andExpect(status().isNotFound());

        String category = sql.queryForObject("SELECT id FROM categories WHERE name = 'Hair'", UUID.class).toString();
        var serviceInput = json.createObjectNode().put("name", "Layered haircut").put("categoryId", category)
                .put("priceMinor", 129900).put("durationMinutes", 45).put("active", true);
        String service = response(authenticated(post(ownerSalon + "/services"), owner, serviceInput)
                .andExpect(status().isCreated())).path("id").asText();
        var staffInput = json.createObjectNode().put("displayName", "Dev").put("active", true);
        staffInput.putArray("serviceIds").add(service);
        String staff = response(authenticated(post(ownerSalon + "/staff"), owner, staffInput)
                .andExpect(status().isCreated())).path("id").asText();
        LocalDate date = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(2);
        authenticated(put(ownerSalon + "/hours/" + date.getDayOfWeek().getValue()), owner,
                json.createObjectNode().put("opensAt", "10:00").put("closesAt", "13:00")).andExpect(status().isOk());
        authenticated(get("/api/admin/salons").param("status", "PENDING"), admin, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(salon));
        authenticated(patch("/api/admin/salons/" + salon), admin,
                json.createObjectNode().put("status", "VERIFIED")).andExpect(status().isNoContent());
        mvc.perform(get("/api/catalog/salons").param("q", "haircut").param("city", "pune").param("category", category)
                        .param("latitude", "18.52").param("longitude", "73.85"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].salon.id").value(salon));
        mvc.perform(get(publicSalon)).andExpect(status().isOk())
                .andExpect(jsonPath("$.staff[0].serviceIds[0]").value(service));
        var assistantInput = json.createObjectNode().put("message", "पुणे में हेयरकट बुक करें " + date).put("language", "hi");
        authenticated(post("/api/customer/assistant"), owner, assistantInput).andExpect(status().isForbidden());
        authenticated(post("/api/customer/assistant"), customer, assistantInput).andExpect(status().isOk())
                .andExpect(jsonPath("$.fallback").value(true))
                .andExpect(jsonPath("$.salons[0].salon.id").value(salon))
                .andExpect(jsonPath("$.offers[0].serviceId").value(service))
                .andExpect(jsonPath("$.offers[0].startsAt").isNotEmpty())
                .andExpect(jsonPath("$.offers[0].priceMinor").value(129900));
        assertThat(sql.queryForObject("SELECT count(*) FROM bookings WHERE salon_id = ?", Long.class, UUID.fromString(salon)))
                .isZero();
        var followUp = json.createObjectNode().put("message", "Can I book on " + date + "?").put("language", "en");
        followUp.putArray("history").addObject().put("role", "user").put("text", "Find a haircut in Pune");
        authenticated(post("/api/customer/assistant"), customer, followUp).andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].startsAt").isNotEmpty());

        String favorite = "/api/customer/favorites";
        authenticated(put(favorite + "/" + salon), customer, null).andExpect(status().isNoContent());
        authenticated(get(favorite), customer, null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(salon));
        var slotsRequest = get(publicSalon + "/slots").param("serviceId", service).param("staffId", staff)
                .param("date", date.toString());
        JsonNode quote = response(mvc.perform(slotsRequest).andExpect(status().isOk())
                .andExpect(jsonPath("$.priceMinor").value(129900)));
        String start = quote.path("slots").path(0).path("startsAt").asText();
        String later = quote.path("slots").path(3).path("startsAt").asText();
        String bookings = "/api/customer/bookings";
        var bookingInput = json.createObjectNode().put("salonId", salon).put("staffId", staff).put("serviceId", service)
                .put("startsAt", start).put("confirmed", false).put("priceMinor", 1).put("currency", "INR");
        authenticated(post(bookings), customer, bookingInput).andExpect(status().isBadRequest());
        bookingInput.put("confirmed", true);
        authenticated(post(bookings), customer, bookingInput).andExpect(status().isConflict());
        bookingInput.put("priceMinor", 129900);
        String booking;
        String bookingCustomer;
        String unrelatedCustomer;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var ready = new java.util.concurrent.CyclicBarrier(2);
            var first = pool.submit(() -> {
                ready.await(10, TimeUnit.SECONDS);
                return authenticated(post(bookings), customer, bookingInput).andReturn().getResponse();
            });
            var second = pool.submit(() -> {
                ready.await(10, TimeUnit.SECONDS);
                return authenticated(post(bookings), otherCustomer, bookingInput).andReturn().getResponse();
            });
            var firstResponse = first.get(15, TimeUnit.SECONDS);
            var secondResponse = second.get(15, TimeUnit.SECONDS);
            assertThat(List.of(firstResponse.getStatus(), secondResponse.getStatus())).containsExactlyInAnyOrder(201, 409);
            boolean firstWon = firstResponse.getStatus() == 201;
            JsonNode created = json.readTree((firstWon ? firstResponse : secondResponse).getContentAsString());
            assertThat(created.path("priceMinor").asInt()).isEqualTo(129900);
            booking = created.path("id").asText();
            bookingCustomer = firstWon ? customer : otherCustomer;
            unrelatedCustomer = firstWon ? otherCustomer : customer;
        }
        assertThat(sql.queryForObject("SELECT count(*) FROM bookings WHERE salon_id = ?", Long.class, UUID.fromString(salon)))
                .isEqualTo(1L);
        authenticated(post(bookings + "/" + booking + "/cancel"), unrelatedCustomer, null).andExpect(status().isNotFound());
        authenticated(get(bookings + "/" + booking + "/slots").param("date", date.toString()), bookingCustomer, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.priceMinor").value(129900));
        var reschedule = json.createObjectNode().put("startsAt", later).put("confirmed", true);
        var changed = response(authenticated(post(bookings + "/" + booking + "/reschedule"), bookingCustomer, reschedule)
                .andExpect(status().isOk()));
        assertThat(OffsetDateTime.parse(changed.path("startsAt").asText()).toInstant())
                .isEqualTo(OffsetDateTime.parse(later).toInstant());
        authenticated(post(bookings + "/" + booking + "/cancel"), bookingCustomer, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        String next = response(authenticated(post(bookings), otherCustomer, bookingInput)
                .andExpect(status().isCreated())).path("id").asText();
        var completed = json.createObjectNode().put("status", "COMPLETED");
        String statusPath = "/api/owner/bookings/" + next + "/status";
        authenticated(patch(statusPath), otherOwner, completed).andExpect(status().isNotFound());
        authenticated(patch(statusPath), owner, completed).andExpect(status().isConflict());
        sql.update("UPDATE bookings SET starts_at = now() - interval '2 hours', ends_at = now() - interval '1 hour' WHERE id = ?",
                UUID.fromString(next));
        authenticated(patch(statusPath), owner, completed).andExpect(status().isOk());
        String review = response(authenticated(post(bookings + "/" + next + "/review"), otherCustomer,
                json.createObjectNode().put("rating", 5).put("body", "Great service")).andExpect(status().isCreated()))
                .path("id").asText();
        mvc.perform(get(publicSalon)).andExpect(status().isOk()).andExpect(jsonPath("$.reviews[0].rating").value(5));
        authenticated(get(ownerSalon + "/overview"), owner, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.revenue[0].bookedValueMinor").value(129900));
        authenticated(patch("/api/admin/reviews/" + review), admin, json.createObjectNode().put("hidden", true))
                .andExpect(status().isNoContent());
        mvc.perform(get(publicSalon)).andExpect(status().isOk()).andExpect(jsonPath("$.reviews").isEmpty());
        String complaint = response(authenticated(post(bookings + "/" + next + "/complaints"), otherCustomer,
                json.createObjectNode().put("body", "Please check this appointment"))
                .andExpect(status().isCreated())).path("id").asText();
        authenticated(get("/api/admin/complaints"), admin, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(complaint));
        authenticated(patch("/api/admin/complaints/" + complaint), admin, json.createObjectNode().put("status", "RESOLVED"))
                .andExpect(status().isNoContent());
        authenticated(get("/api/admin/bookings"), admin, null).andExpect(status().isOk());
        authenticated(get("/api/admin/reviews"), admin, null).andExpect(status().isOk());
        authenticated(get("/api/admin/overview"), admin, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.daily.length()").value(14));
        String account = response(authenticated(get("/api/admin/users").param("q", "different-customer@example.test"), admin, null)
                .andExpect(status().isOk())).path(0).path("id").asText();
        authenticated(patch("/api/admin/users/" + account), admin, json.createObjectNode().put("enabled", false))
                .andExpect(status().isNoContent());
        authenticated(get("/api/customer/bookings"), otherCustomer, null).andExpect(status().isUnauthorized());
    }

    private String access(String email, String role) throws Exception {
        return response(register(email, role).andExpect(status().isCreated())).path("accessToken").asText();
    }

    private String adminAccess() throws Exception {
        return response(request("login", credentials("integration-admin@example.test", "test-password-9342"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.profile.role").value("ADMIN"))).path("accessToken").asText();
    }

    private JsonNode response(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private ResultActions authenticated(MockHttpServletRequestBuilder request, String token, JsonNode body)
            throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private ResultActions register(String email, String role) throws Exception {
        return request("register", json.createObjectNode()
                .put("email", email).put("password", "test-password-9342").put("displayName", "Avery").put("role", role));
    }

    private JsonNode credentials(String email, String password) {
        return json.createObjectNode().put("email", email).put("password", password);
    }

    private JsonNode refreshBody(String value) {
        return json.createObjectNode().put("refreshToken", value);
    }

    private ResultActions request(String action, JsonNode body) throws Exception {
        return mvc.perform(post("/api/auth/" + action).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }
}
