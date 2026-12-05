package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CurrentActor {
    private final UserRepository users;
    public CurrentActor(UserRepository users) { this.users = users; }

    @Transactional(readOnly = true)
    public User requireUser() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccessPrincipal principal)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Autenticação necessária.");
        }
        return users.findById(principal.getUserId())
                .filter(user -> user.hasSystemAccess() && user.getAccessVersion() == principal.getAccessVersion())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Acesso revogado."));
    }

    @Transactional(readOnly = true)
    public User requireManagement() {
        User user = requireUser();
        if (user.getRole() != Role.MANAGEMENT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso restrito à Direção.");
        }
        return user;
    }
}
