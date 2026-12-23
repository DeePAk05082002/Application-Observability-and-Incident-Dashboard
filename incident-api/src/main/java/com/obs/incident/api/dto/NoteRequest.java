package com.obs.incident.api.dto;

import jakarta.validation.constraints.NotBlank;

public record NoteRequest(@NotBlank String message, String actor) {
}
