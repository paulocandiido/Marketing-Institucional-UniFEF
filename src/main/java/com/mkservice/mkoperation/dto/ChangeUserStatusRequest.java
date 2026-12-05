package com.mkservice.mkoperation.dto;

import jakarta.validation.constraints.NotNull;

public record ChangeUserStatusRequest(@NotNull Boolean active) {
}
