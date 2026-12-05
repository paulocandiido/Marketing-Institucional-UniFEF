package com.mkservice.mkoperation.security;
import com.mkservice.mkoperation.service.AccountSecurityService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SensitiveActionFilterTest {
    @Test void sensitiveMutationNeedsFreshProofBeforeController()throws Exception{
        var security=mock(AccountSecurityService.class);var filter=new SensitiveActionFilter(security,true);var request=new MockHttpServletRequest("POST","/api/publications/abc/confirm");request.setServletPath("/api/publications/abc/confirm");request.setUserPrincipal(()->"person");
        var response=new MockHttpServletResponse();var chain=new MockFilterChain();filter.doFilter(request,response,chain);assertEquals(403,response.getStatus());assertNull(chain.getRequest());assertTrue(response.getContentAsString().contains("REAUTH_REQUIRED"));
        var session=new MockHttpSession();request.setSession(session);when(security.recent(session)).thenReturn(true);response=new MockHttpServletResponse();filter.doFilter(request,response,chain);assertNotNull(chain.getRequest());
    }
    @Test void protectedReadDoesNotRequireReauthentication()throws Exception{var request=new MockHttpServletRequest("GET","/api/users");request.setServletPath("/api/users");request.setUserPrincipal(()->"person");var chain=new MockFilterChain();new SensitiveActionFilter(mock(AccountSecurityService.class),true).doFilter(request,new MockHttpServletResponse(),chain);assertNotNull(chain.getRequest());}
    @Test void connectionApprovalAndReceiptBindingUseTheSameGate()throws Exception{
        for(String path:java.util.List.of("/api/instagram-accounts/abc/connection/authorize","/api/instagram-accounts/abc/connection/refresh","/api/publications/destinations/abc/decision","/api/publications/destinations/abc/reconciliation","/api/courses")){
            var request=new MockHttpServletRequest("POST",path);request.setServletPath(path);request.setUserPrincipal(()->"person");var chain=new MockFilterChain();var response=new MockHttpServletResponse();
            new SensitiveActionFilter(mock(AccountSecurityService.class),true).doFilter(request,response,chain);assertEquals(403,response.getStatus(),path);assertNull(chain.getRequest());
        }
    }
}
