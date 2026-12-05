package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class ActiveUserFilter extends OncePerRequestFilter {
    private final UserRepository users;
    private final ActiveSessions sessions;
    public ActiveUserFilter(UserRepository users, ActiveSessions sessions) {
        this.users = users;
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)) {
            if (!(authentication.getPrincipal() instanceof AccessPrincipal principal)) {
                reject(request, response);
                return;
            }
            var user = users.findById(principal.getUserId());
            if (user.isEmpty() || !user.get().hasSystemAccess()
                    || user.get().getAccessVersion() != principal.getAccessVersion()) {
                reject(request, response);
                return;
            }
            var refreshed = new AccessPrincipal(user.get(), false);
            var token = UsernamePasswordAuthenticationToken.authenticated(refreshed, null, refreshed.getAuthorities());
            SecurityContextHolder.getContext().setAuthentication(token);
            var session = request.getSession(false);
            if (session != null) { sessions.register(principal.getUserId(), session); }
        }
        chain.doFilter(request, response);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response) throws IOException {
        SecurityContextHolder.clearContext();
        var session = request.getSession(false);
        if (session != null) { session.invalidate(); }
        SecurityResponses.write(response, 401, "Acesso revogado. Entre novamente.");
    }
}
