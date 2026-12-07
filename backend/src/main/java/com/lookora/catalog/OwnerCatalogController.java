package com.lookora.catalog;

import static com.lookora.catalog.CatalogModels.*;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@RestController
@RequestMapping("/api/owner/salons")
@SecurityRequirement(name = "bearerAuth")
class OwnerCatalogController {
    private final CatalogService catalog;

    OwnerCatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    List<Salon> salons(@AuthenticationPrincipal Jwt jwt) {
        return catalog.owned(owner(jwt));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Salon register(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SalonInput input) {
        return catalog.saveSalon(owner(jwt), null, input);
    }

    @GetMapping("/{salon}")
    Details details(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon) {
        return catalog.ownedDetails(owner(jwt), salon);
    }

    @PutMapping("/{salon}")
    Salon update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @Valid @RequestBody SalonInput input) {
        return catalog.saveSalon(owner(jwt), salon, input);
    }

    @PostMapping("/{salon}/services")
    @ResponseStatus(HttpStatus.CREATED)
    Service addService(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon,
            @Valid @RequestBody ServiceInput input) {
        return catalog.saveService(owner(jwt), salon, null, input);
    }

    @PutMapping("/{salon}/services/{service}")
    Service updateService(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @PathVariable UUID service,
            @Valid @RequestBody ServiceInput input) {
        return catalog.saveService(owner(jwt), salon, service, input);
    }

    @PostMapping("/{salon}/staff")
    @ResponseStatus(HttpStatus.CREATED)
    Staff addStaff(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @Valid @RequestBody StaffInput input) {
        return catalog.saveStaff(owner(jwt), salon, null, input);
    }

    @PutMapping("/{salon}/staff/{staff}")
    Staff updateStaff(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @PathVariable UUID staff,
            @Valid @RequestBody StaffInput input) {
        return catalog.saveStaff(owner(jwt), salon, staff, input);
    }

    @PutMapping("/{salon}/hours/{weekday}")
    Hours setHours(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @PathVariable @Min(1) @Max(7) int weekday,
            @Valid @RequestBody HoursInput input) {
        return catalog.setHours(owner(jwt), salon, weekday, input);
    }

    @DeleteMapping("/{salon}/hours/{weekday}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void closeDay(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @PathVariable @Min(1) @Max(7) int weekday) {
        catalog.closeDay(owner(jwt), salon, weekday);
    }

    @GetMapping("/{salon}/staff/{staff}/availability")
    List<Availability> availability(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @PathVariable UUID staff) {
        return catalog.availability(owner(jwt), salon, staff);
    }

    @PostMapping("/{salon}/staff/{staff}/availability")
    @ResponseStatus(HttpStatus.CREATED)
    Availability addAvailability(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @PathVariable UUID staff,
            @Valid @RequestBody AvailabilityInput input) {
        return catalog.addAvailability(owner(jwt), salon, staff, input);
    }

    @DeleteMapping("/{salon}/staff/{staff}/availability/{window}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteAvailability(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon, @PathVariable UUID staff,
            @PathVariable UUID window) {
        catalog.deleteAvailability(owner(jwt), salon, staff, window);
    }

    private static UUID owner(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
