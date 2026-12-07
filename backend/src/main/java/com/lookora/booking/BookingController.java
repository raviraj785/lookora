package com.lookora.booking;

import static com.lookora.booking.BookingModels.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@RestController
class BookingController {
    private final BookingService bookings;

    BookingController(BookingService bookings) {
        this.bookings = bookings;
    }

    @GetMapping("/api/catalog/salons/{salon}/slots")
    Quote slots(@PathVariable UUID salon, @RequestParam UUID serviceId, @RequestParam UUID staffId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return bookings.slots(salon, serviceId, staffId, date);
    }

    @GetMapping("/api/customer/bookings")
    @SecurityRequirement(name = "bearerAuth")
    List<Appointment> bookings(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset) {
        return bookings.customerBookings(user(jwt), offset);
    }

    @PostMapping("/api/customer/bookings")
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.CREATED)
    Appointment create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BookingInput input) {
        return bookings.create(user(jwt), input);
    }

    @PostMapping("/api/customer/bookings/{booking}/reschedule")
    @SecurityRequirement(name = "bearerAuth")
    Appointment reschedule(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID booking,
            @Valid @RequestBody RescheduleInput input) {
        return bookings.reschedule(user(jwt), booking, input);
    }

    @GetMapping("/api/customer/bookings/{booking}/slots")
    @SecurityRequirement(name = "bearerAuth")
    Quote rescheduleSlots(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID booking,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return bookings.rescheduleSlots(user(jwt), booking, date);
    }

    @PostMapping("/api/customer/bookings/{booking}/cancel")
    @SecurityRequirement(name = "bearerAuth")
    Appointment cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID booking) {
        return bookings.cancel(user(jwt), booking);
    }

    @PostMapping("/api/customer/bookings/{booking}/review")
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, UUID> review(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID booking,
            @Valid @RequestBody ReviewInput input) {
        return Map.of("id", bookings.review(user(jwt), booking, input));
    }

    @PostMapping("/api/customer/bookings/{booking}/complaints")
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, UUID> complaints(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID booking,
            @Valid @RequestBody ComplaintInput input) {
        return Map.of("id", bookings.complain(user(jwt), booking, input));
    }

    @GetMapping("/api/owner/salons/{salon}/bookings")
    @SecurityRequirement(name = "bearerAuth")
    List<Appointment> ownerBookings(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset) {
        return bookings.ownerBookings(user(jwt), salon, offset);
    }

    @PatchMapping("/api/owner/bookings/{booking}/status")
    @SecurityRequirement(name = "bearerAuth")
    Appointment ownerStatus(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID booking,
            @Valid @RequestBody StatusInput input) {
        return bookings.ownerStatus(user(jwt), booking, input.status());
    }

    @GetMapping("/api/owner/salons/{salon}/overview")
    @SecurityRequirement(name = "bearerAuth")
    Overview overview(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon) {
        return bookings.overview(user(jwt), salon);
    }

    private static UUID user(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
