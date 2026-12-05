package com.mkservice.mkoperation.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "app_users", uniqueConstraints = {
        @UniqueConstraint(name = "uk_app_users_email", columnNames = "email"),
        @UniqueConstraint(name = "uk_app_users_username", columnNames = "username")
})
public class User {

    @Id
    private UUID id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false, length = 100)
    private String username;

    @Column(nullable = false, length = 254)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Role role;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "activation_pending", nullable = false)
    private boolean activationPending;

    @Column(name = "can_publish", nullable = false)
    private boolean canPublish;

    @Column(name = "marketing_lead", nullable = false)
    private boolean marketingLead;

    @Column(name = "publishing_version", nullable = false)
    private long publishingVersion;

    @JsonIgnore
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "access_version", nullable = false)
    private long accessVersion;

    @Version
    @Column(nullable = false)
    private long version;

    protected User() {
    }

    public User(String name, String username, String email, Role role, String passwordHash) {
        this.id = UUID.randomUUID();
        this.createdAt = Instant.now();
        this.active = true;
        this.username = UsernamePolicy.requireValid(username);
        this.passwordHash = requiredPasswordHash(passwordHash);
        updateProfile(name, email);
        this.role = Objects.requireNonNull(role, "role must not be null");
    }

    public void updateProfile(String name, String email) {
        String validName = requiredText(name, "name", 150);
        String validEmail = requiredText(email, "email", 254).toLowerCase(Locale.ROOT);
        if (this.email != null && !this.email.equals(validEmail)) { accessVersion++; }
        this.name = validName;
        this.email = validEmail;
    }

    public void changeRole(Role role) {
        Role requestedRole = Objects.requireNonNull(role, "role must not be null");
        if (this.role != requestedRole) {
            this.role = requestedRole;
            accessVersion++;
        }
    }

    public void activate() {
        if (!active) {
            active = true;
            accessVersion++;
        }
    }

    public void invalidateSessions() { accessVersion++; }

    public void deactivate() {
        if (active) {
            active = false;
            accessVersion++;
        }
    }

    public void changePasswordHash(String passwordHash) {
        String requestedHash = requiredPasswordHash(passwordHash);
        if (!this.passwordHash.equals(requestedHash)) {
            this.passwordHash = requestedHash;
            accessVersion++;
        }
    }

    public void requireInitialActivation() {
        if (!activationPending) { activationPending = true; accessVersion++; }
    }

    public void completeInitialActivation(String hash) {
        if (!active || !activationPending) { throw new IllegalStateException("Account cannot be activated"); }
        changePasswordHash(hash);
        activationPending = false;
    }

    public void changePublishingPermissions(boolean canPublish, boolean marketingLead) {
        if (role != Role.MARKETING && (canPublish || marketingLead)) {
            throw new IllegalArgumentException("Publishing permissions belong to Marketing");
        }
        if (this.canPublish != canPublish) { publishingVersion++; }
        this.canPublish = canPublish;
        this.marketingLead = marketingLead;
    }

    private static String requiredPasswordHash(String value) {
        Objects.requireNonNull(value, "passwordHash must not be null");
        if (value.isBlank() || value.length() > 100) {
            throw new IllegalArgumentException("passwordHash is invalid");
        }
        return value;
    }

    private static String requiredText(String value, String field, int maximumLength) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maximumLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getUsername() { return username; }
    public String getEmail() { return email; }
    public Role getRole() { return role; }
    public boolean isActive() { return active; }
    public boolean isActivationPending() { return activationPending; }
    public boolean hasSystemAccess() { return active && !activationPending; }
    public boolean canPublish() { return role == Role.MARKETING && canPublish; }
    public boolean isMarketingLead() { return role == Role.MARKETING && marketingLead; }
    public long getPublishingVersion() { return publishingVersion; }
    @JsonIgnore
    public String getPasswordHash() { return passwordHash; }
    public Instant getCreatedAt() { return createdAt; }
    public long getAccessVersion() { return accessVersion; }
    public long getVersion() { return version; }
}
