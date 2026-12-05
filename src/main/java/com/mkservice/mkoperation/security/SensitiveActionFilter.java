package com.mkservice.mkoperation.security;
import com.mkservice.mkoperation.service.AccountSecurityService;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/** Runs before controllers, so an explicit reauthentication retry has no prior side effects. */
public class SensitiveActionFilter extends OncePerRequestFilter {
    private final AccountSecurityService security;private final boolean enabled;
    public SensitiveActionFilter(AccountSecurityService security,boolean enabled){this.security=security;this.enabled=enabled;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
        String path=request.getServletPath();boolean mutation=!java.util.Set.of("GET","HEAD","OPTIONS").contains(request.getMethod());
        boolean sensitive=path.startsWith("/api/users")||path.matches("/api/publications/[^/]+/confirm")
                ||path.startsWith("/api/instagram-accounts")||path.startsWith("/api/courses")
                ||path.matches("/api/publications/destinations/[^/]+/(decision|reconciliation)");
        if(enabled&&mutation&&sensitive&&request.getUserPrincipal()!=null&&!security.recent(request.getSession(false))){SecurityResponses.write(response,403,"REAUTH_REQUIRED: Confirme sua identidade antes desta operação.");return;}
        chain.doFilter(request,response);
    }
}
