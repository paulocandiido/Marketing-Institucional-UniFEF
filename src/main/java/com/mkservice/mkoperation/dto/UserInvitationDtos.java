package com.mkservice.mkoperation.dto;

import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.UsernamePolicy;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public final class UserInvitationDtos {
    private UserInvitationDtos() { }

    public record CreateRequest(@NotBlank @Size(max=150) String name,
            @NotBlank @Pattern(regexp=UsernamePolicy.INPUT_PATTERN) String username,
            @NotBlank @Email @Size(max=254) String email, @NotNull Role role,
            Set<UUID> courseIds, boolean canPublish) { }

    public record Issued(UUID userId, String activationPath, Instant expiresAt) {
        @Override public String toString() { return "Issued[userId="+userId+", activationPath=[redacted]]"; }
    }

    // Secret fields are validated inside the service, never placed in binding error messages.
    public record InspectRequest(String token) {
        @Override public String toString() { return "InspectRequest[redacted]"; }
    }
    public record ActivateRequest(String token, String password, String passwordConfirmation) {
        @Override public String toString() { return "ActivateRequest[redacted]"; }
    }
    public record Preview(String name, String username) { }
}
