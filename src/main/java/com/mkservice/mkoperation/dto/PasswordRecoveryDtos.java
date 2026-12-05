package com.mkservice.mkoperation.dto;

import java.time.Instant;
import java.util.UUID;

public final class PasswordRecoveryDtos {
    private PasswordRecoveryDtos() { }
    public record Issued(UUID userId, String recoveryPath, Instant expiresAt) {
        @Override public String toString() { return "Issued[userId="+userId+", recoveryPath=[redacted]]"; }
    }
    // Validate secrets in the service; do not include their values in binding errors.
    public record InspectRequest(String token) {
        @Override public String toString() { return "InspectRequest[redacted]"; }
    }
    public record ResetRequest(String token, String password, String passwordConfirmation) {
        @Override public String toString() { return "ResetRequest[redacted]"; }
    }
    public record Preview(String name, String username) { }
    public record CurrentPasswordRequest(String currentPassword) {
        @Override public String toString(){return "CurrentPasswordRequest[redacted]";}
    }
    public record ChangePasswordRequest(String currentPassword,String password,String passwordConfirmation) {
        @Override public String toString(){return "ChangePasswordRequest[redacted]";}
    }
}
