package com.lookora.assistant;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/customer/assistant")
@SecurityRequirement(name = "bearerAuth")
class AssistantController {
    record Turn(@NotBlank @Pattern(regexp = "user|assistant") String role, @NotBlank @Size(max = 500) String text) {}
    record Input(@NotBlank @Size(max = 500) String message, @NotNull @Pattern(regexp = "en|hi") String language,
            @Size(max = 6) List<@NotNull @Valid Turn> history) {}

    private final AssistantService assistant;

    AssistantController(AssistantService assistant) {
        this.assistant = assistant;
    }

    @PostMapping
    AssistantService.Reply search(@AuthenticationPrincipal Jwt jwt, @RequestBody @Valid Input input) {
        return assistant.search(UUID.fromString(jwt.getSubject()), input);
    }
}
