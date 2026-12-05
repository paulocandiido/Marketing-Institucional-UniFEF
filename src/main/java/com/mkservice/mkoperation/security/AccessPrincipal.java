package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.domain.User;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public final class AccessPrincipal implements UserDetails, CredentialsContainer {
    private static final long serialVersionUID = 1L;
    private final UUID userId;
    private final long accessVersion;
    private final String username;
    private final boolean active;
    private final List<GrantedAuthority> authorities;
    private String password;

    public AccessPrincipal(User user, boolean includeCredentials) {
        userId = user.getId();
        accessVersion = user.getAccessVersion();
        username = user.getUsername();
        active = user.hasSystemAccess();
        authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
        password = includeCredentials ? user.getPasswordHash() : null;
    }

    public UUID getUserId() { return userId; }
    public long getAccessVersion() { return accessVersion; }
    @Override public String getUsername() { return username; }
    @Override public String getPassword() { return password; }
    @Override public boolean isEnabled() { return active; }
    @Override public Collection<? extends GrantedAuthority> getAuthorities() { return authorities; }
    @Override public void eraseCredentials() { password = null; }
}
