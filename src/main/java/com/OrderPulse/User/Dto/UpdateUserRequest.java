package com.OrderPulse.User.Dto;

import jakarta.validation.constraints.Size;

public record UpdateUserRequest(
        @Size(max = 120, message = "Full name must be at most 120 characters")
        String fullName,

        @Size(max = 20, message = "Phone must be at most 20 characters")
        String phone
) {
}
