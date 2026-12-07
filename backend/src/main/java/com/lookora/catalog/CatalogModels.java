package com.lookora.catalog;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public final class CatalogModels {
    private CatalogModels() {}

    public record Salon(UUID id, String name, String description, String address, String city,
            Double latitude, Double longitude, String timezone, String currency, String verificationStatus) {}
    public record Category(UUID id, String name) {}
    public record Service(UUID id, UUID categoryId, String name, String description,
            int priceMinor, int durationMinutes, boolean active) {}
    public record Staff(UUID id, String displayName, boolean active, Set<UUID> serviceIds) {}
    public record Hours(int weekday, LocalTime opensAt, LocalTime closesAt) {}
    public record Availability(UUID id, OffsetDateTime startsAt, OffsetDateTime endsAt, boolean available) {}
    public record Review(UUID id, int rating, String body, OffsetDateTime createdAt) {}
    public record Details(Salon salon, List<Service> services, List<Staff> staff, List<Hours> hours, List<Review> reviews) {}
    public record Result(Salon salon, Double distanceKm) {}

    public record SalonInput(
            @NotBlank @Size(max = 140) String name,
            @Size(max = 2000) String description,
            @NotBlank @Size(max = 300) String address,
            @NotBlank @Size(max = 100) String city,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @NotBlank @Size(max = 100) String timezone,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency) {}
    public record ServiceInput(
            @NotNull UUID categoryId,
            @NotBlank @Size(max = 140) String name,
            @Size(max = 1500) String description,
            @NotNull @PositiveOrZero Integer priceMinor,
            @NotNull @Min(5) @Max(720) Integer durationMinutes,
            @NotNull Boolean active) {}
    public record StaffInput(
            @NotBlank @Size(max = 100) String displayName,
            @NotNull Boolean active,
            @NotNull @Size(max = 100) Set<@NotNull UUID> serviceIds) {}
    public record HoursInput(@NotNull LocalTime opensAt, @NotNull LocalTime closesAt) {}
    public record AvailabilityInput(
            @NotNull OffsetDateTime startsAt, @NotNull OffsetDateTime endsAt, @NotNull Boolean available) {}
}
