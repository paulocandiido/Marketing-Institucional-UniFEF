package com.mkservice.mkoperation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record UpdateInstagramAccountRequest(
        @NotBlank @Pattern(regexp = "[a-zA-Z0-9._]{1,100}") String username,
        @NotBlank @Size(max = 150) String displayName,
        @NotNull @PositiveOrZero Long version) { }
