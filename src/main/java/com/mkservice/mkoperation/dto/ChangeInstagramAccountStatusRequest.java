package com.mkservice.mkoperation.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record ChangeInstagramAccountStatusRequest(
        @NotNull Boolean active,
        @NotNull @PositiveOrZero Long version) { }
