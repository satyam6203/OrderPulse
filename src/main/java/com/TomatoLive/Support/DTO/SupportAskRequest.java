package com.TomatoLive.Support.DTO;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record SupportAskRequest(
        @NotNull(message = "orderId is required")
        @JsonAlias("order_id")
        UUID orderId,

        @NotBlank(message = "question is required")
        @Size(max = 500, message = "question must be at most 500 characters")
        String question
) {
}
