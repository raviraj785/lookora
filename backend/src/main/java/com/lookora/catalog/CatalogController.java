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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

@RestController
class CatalogController {
    private final CatalogService catalog;

    CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/api/catalog/categories")
    List<Category> categories() {
        return catalog.categories();
    }

    @GetMapping("/api/catalog/salons")
    List<Result> discover(
            @RequestParam(defaultValue = "") @Size(max = 150) String q,
            @RequestParam(defaultValue = "") @Size(max = 100) String city,
            @RequestParam(required = false) UUID category,
            @RequestParam(required = false) Double latitude,
            @RequestParam(required = false) Double longitude,
            @RequestParam(defaultValue = "25") @Min(1) @Max(250) int radiusKm,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset,
            @RequestParam(defaultValue = "30") @Min(1) @Max(100) int limit) {
        return catalog.discover(q, city, category, latitude, longitude, radiusKm, offset, limit);
    }

    @GetMapping("/api/catalog/salons/{salon}")
    Details details(@PathVariable UUID salon) {
        return catalog.details(salon);
    }

    @GetMapping("/api/customer/favorites")
    @SecurityRequirement(name = "bearerAuth")
    List<Salon> favorites(@AuthenticationPrincipal Jwt jwt) {
        return catalog.favorites(UUID.fromString(jwt.getSubject()));
    }

    @PutMapping("/api/customer/favorites/{salon}")
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void favorite(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon) {
        catalog.favorite(UUID.fromString(jwt.getSubject()), salon, true);
    }

    @DeleteMapping("/api/customer/favorites/{salon}")
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unfavorite(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID salon) {
        catalog.favorite(UUID.fromString(jwt.getSubject()), salon, false);
    }
}
