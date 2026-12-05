package com.mkservice.mkoperation.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.authentication.WebAuthenticationDetails;

/** The one-time code is consumed before Spring can store an authenticated context. */
final class MfaAuthenticationDetails extends WebAuthenticationDetails {
    private String code;
    MfaAuthenticationDetails(HttpServletRequest request){super(request);code=request.getParameter("otp");}
    String consume(){String value=code;code=null;return value;}
    @Override public String toString(){return "MfaAuthenticationDetails[redacted]";}
}
