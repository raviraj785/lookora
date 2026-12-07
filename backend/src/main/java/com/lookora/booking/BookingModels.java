package com.lookora.booking;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public final class BookingModels {
    private BookingModels() {}

    public enum Status { CONFIRMED, CANCELLED, COMPLETED, NO_SHOW }
    public record Slot(OffsetDateTime startsAt, OffsetDateTime endsAt) {}
    public record Quote(String salonName, String serviceName, String staffName, int priceMinor,
            String currency, List<Slot> slots) {}
    public record Appointment(UUID id, UUID salonId, String salonName, UUID staffId, String staffName,
            UUID serviceId, String serviceName, OffsetDateTime startsAt, OffsetDateTime endsAt,
            Status status, long priceMinor, String currency) {}
    public record BookingInput(@NotNull UUID salonId, @NotNull UUID serviceId, @NotNull UUID staffId,
            @NotNull OffsetDateTime startsAt, @NotNull @PositiveOrZero Integer priceMinor,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency, @NotNull @AssertTrue Boolean confirmed) {}
    public record RescheduleInput(@NotNull OffsetDateTime startsAt, @NotNull @AssertTrue Boolean confirmed) {}
    public record StatusInput(@NotNull Status status) {}
    public record ReviewInput(@NotNull @Min(1) @Max(5) Integer rating, @Size(max = 2000) String body) {}
    public record ComplaintInput(@NotBlank @Size(max = 2000) String body) {}
    public record Revenue(String currency, long completedBookings, long bookedValueMinor) {}
    public record Overview(long upcoming, long completed, long cancelled, List<Revenue> revenue) {}
}
