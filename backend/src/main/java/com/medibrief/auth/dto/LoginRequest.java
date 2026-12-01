package com.medibrief.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** username is an email (doctors) or a phone number (patients). */
public record LoginRequest(
        @NotBlank String username,
        @NotBlank String password) {
}
