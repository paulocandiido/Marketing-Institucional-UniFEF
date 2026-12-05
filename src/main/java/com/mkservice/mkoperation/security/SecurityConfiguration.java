package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.domain.UsernamePolicy;
import jakarta.servlet.http.HttpSessionListener;
import org.springframework.http.HttpMethod;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

@Configuration
public class SecurityConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean
    UserDetailsService userDetailsService(UserRepository users) {
        return username -> users.findByUsername(UsernamePolicy.normalize(username))
                .map(user -> new AccessPrincipal(user, true))
                .orElseThrow(() -> new UsernameNotFoundException("Credenciais inválidas."));
    }

    @Bean
    DaoAuthenticationProvider authenticationProvider(UserDetailsService users, PasswordEncoder encoder,
            UserRepository repository,com.mkservice.mkoperation.service.AccountSecurityService security) {
        var provider = new DaoAuthenticationProvider(users){
            @Override protected void additionalAuthenticationChecks(org.springframework.security.core.userdetails.UserDetails details,
                    org.springframework.security.authentication.UsernamePasswordAuthenticationToken authentication){
                String code=authentication.getDetails() instanceof MfaAuthenticationDetails mfa?mfa.consume():null;
                super.additionalAuthenticationChecks(details,authentication);
                if(!(details instanceof AccessPrincipal principal))throw new org.springframework.security.authentication.BadCredentialsException("Credenciais inválidas.");
                var user=repository.findById(principal.getUserId()).filter(person->person.hasSystemAccess()&&person.getAccessVersion()==principal.getAccessVersion())
                        .orElseThrow(()->new org.springframework.security.authentication.BadCredentialsException("Credenciais inválidas."));
                if(security.enabled(user.getId())&&(code==null||code.isBlank()))throw new SecondFactorRequiredException();
                try{security.login(user,code);}catch(RuntimeException failure){throw new org.springframework.security.authentication.BadCredentialsException("Credenciais inválidas.");}
            }
        };
        provider.setPasswordEncoder(encoder);
        return provider;
    }

    @Bean
    ServletListenerRegistrationBean<HttpSessionListener> sessionListener(ActiveSessions sessions) {
        return new ServletListenerRegistrationBean<>(sessions);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, UserRepository users, ActiveSessions sessions,
            LoginAttemptLimiter limiter, CurrentActor currentActor, DaoAuthenticationProvider provider,
            SecurityAuditService audit, com.mkservice.mkoperation.service.AccountSecurityService accountSecurity, LoginDeviceProof devices,
            @Value("${mkoperation.security.reauthentication-required:false}") boolean reauthentication,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie,
            @Value("${server.servlet.session.cookie.name:JSESSIONID}") String sessionCookieName) throws Exception {
        var csrfTokens=new org.springframework.security.web.csrf.CookieCsrfTokenRepository();
        csrfTokens.setCookieName(secureCookie?"__Host-MKOP_CSRF":"MKOP_CSRF");
        csrfTokens.setHeaderName("X-CSRF-TOKEN");
        csrfTokens.setCookieCustomizer(cookie->cookie.httpOnly(true).secure(secureCookie).sameSite("Lax").path("/"));
        http.authenticationProvider(provider)
                .csrf(csrf->csrf.csrfTokenRepository(csrfTokens))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(new SessionAsyncContinuation()).permitAll()
                        .requestMatchers(HttpMethod.GET,"/","/index.html","/assets/**","/favicon.svg","/manifest.webmanifest","/share-worker.js", "/api/meta/media/*/*").permitAll()
                        .requestMatchers(HttpMethod.HEAD,"/api/meta/media/*/*").permitAll()
                        .requestMatchers("/api/auth/csrf", "/api/auth/login", "/api/runtime", "/api/local-setup", "/error").permitAll()
                        .requestMatchers(HttpMethod.POST,"/api/account-activation", "/api/account-activation/inspect").permitAll()
                        .requestMatchers(HttpMethod.POST,"/api/users/*/password-recovery/email").hasRole("MANAGEMENT")
                        .requestMatchers(HttpMethod.POST,"/api/password-recovery", "/api/password-recovery/inspect").permitAll()
                        .requestMatchers("/api/audit", "/api/audit/**").hasRole("MANAGEMENT")
                        .requestMatchers("/api/incoming-media", "/api/incoming-media/**").hasRole("MARKETING")
                        .requestMatchers("/api/marketing-members").hasRole("MANAGEMENT")
                        .requestMatchers(HttpMethod.PATCH,"/api/users/*/publishing-permissions").hasRole("MANAGEMENT")
                        .anyRequest().authenticated())
                .headers(headers->headers.referrerPolicy(referrer->referrer.policy(
                        org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .contentSecurityPolicy(csp->csp.policyDirectives(
                        "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' blob: data:; media-src 'self' blob:; connect-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'")))
                .requestCache(cache -> cache.disable())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) ->
                                SecurityResponses.write(response, 401, "Autenticação necessária."))
                        .accessDeniedHandler((request, response, exception) ->
                                SecurityResponses.write(response, 403, "Operação não autorizada.")))
                .httpBasic(basic -> basic.disable())
                .formLogin(login -> login.loginPage("/api/auth/login").loginProcessingUrl("/api/auth/login")
                        .authenticationDetailsSource(MfaAuthenticationDetails::new)
                        .successHandler((request, response, authentication) -> {
                            try {
                                var user = currentActor.requireUser();
                                audit.login(user.getId());
                                sessions.register(user.getId(), request.getSession());
                                limiter.loginSucceeded(user.getUsername());
                                devices.issue(user,request,response);
                                response.setStatus(204);
                            } catch (org.springframework.web.server.ResponseStatusException exception) {
                                org.springframework.security.core.context.SecurityContextHolder.clearContext();
                                request.getSession().invalidate();
                                SecurityResponses.write(response, 401, "Credenciais inválidas.");
                            } catch (RuntimeException exception) {
                                org.springframework.security.core.context.SecurityContextHolder.clearContext();
                                request.getSession().invalidate();
                                SecurityResponses.write(response, 503, "Autenticação temporariamente indisponível.");
                            }
                        })
                        .failureHandler((request, response, exception) -> {
                            var session=request.getSession(false);if(session!=null)session.invalidate();
                            if(exception instanceof SecondFactorRequiredException){
                                response.setStatus(401);response.setContentType("application/problem+json");response.setCharacterEncoding("UTF-8");
                                response.getWriter().write("{\"status\":401,\"code\":\"MFA_REQUIRED\",\"title\":\"Confirme o código do autenticador ou de recuperação.\"}");
                            }else {
                                limiter.loginFailed(request.getParameter("username"),(String)request.getAttribute(LoginRateLimitFilter.DEVICE_ATTRIBUTE));
                                SecurityEvents.record(SecurityEvents.Event.LOGIN_REJECTED);
                                SecurityResponses.write(response,401,"Credenciais inválidas.");
                            }
                        }))
                .logout(logout -> logout.logoutUrl("/api/auth/logout")
                        .invalidateHttpSession(true).deleteCookies(sessionCookieName)
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
                .addFilterBefore(new LoginRateLimitFilter(limiter,devices), UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new ActivationRateLimitFilter(), UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new ActiveUserFilter(users, sessions), AuthorizationFilter.class)
                .addFilterBefore(new SignedMediaDiagnosticsFilter(),ActiveUserFilter.class)
                .addFilterAfter(new SensitiveActionFilter(accountSecurity,reauthentication),ActiveUserFilter.class);
        return http.build();
    }
}
