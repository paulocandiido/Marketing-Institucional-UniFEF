package com.mkservice.mkoperation.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Instant;

public final class InstagramConnectionDtos {
    private InstagramConnectionDtos() { }
    public record AuthorizeRequest(@NotNull @PositiveOrZero Long version) { }
    public record AuthorizationResponse(String authorizationUrl, Instant expiresAt) { }
    public record ConnectionResponse(String status, String instagramUserId, String username,
            Instant expiresAt, Instant lastVerifiedAt, boolean canRefresh) { }
    public record ConfigurationResponse(boolean enabled) { }
}
