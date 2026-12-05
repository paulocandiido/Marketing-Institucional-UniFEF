package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.UserRepository;
import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.util.*;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** A prior full login can bypass an account-name throttle, never password/MFA/authorization. */
@Component
public final class LoginDeviceProof {
    static final String COOKIE="MKOP_LOGIN_DEVICE";
    static final String HOST_COOKIE="__Host-MKOP_LOGIN_DEVICE";
    private final HashMap<String,Proof> proofs=new HashMap<>();
    private final UserRepository users;private final Clock clock;private final SecureRandom random=new SecureRandom();
    @org.springframework.beans.factory.annotation.Autowired
    public LoginDeviceProof(UserRepository users){this(users,Clock.systemUTC());}
    LoginDeviceProof(UserRepository users,Clock clock){this.users=users;this.clock=clock;}
    public String verified(HttpServletRequest request,String username){
        String expected=request.isSecure()?HOST_COOKIE:COOKIE;
        String token=null;if(request.getCookies()!=null)for(Cookie cookie:request.getCookies())if(expected.equals(cookie.getName()))token=cookie.getValue();
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))return null;
        String key=hash(token);Proof proof;
        synchronized(this){proof=proofs.get(key);}
        if(proof==null||proof.expires<=clock.millis()||!proof.username.equals(UsernamePolicy.normalize(username)))return null;
        return users.findById(proof.user).filter(u->u.hasSystemAccess()&&u.getAccessVersion()==proof.revision).isPresent()?key:null;
    }
    public void issue(User user,HttpServletRequest request,HttpServletResponse response){
        byte[] bytes=new byte[32];random.nextBytes(bytes);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        long now=clock.millis();
        synchronized(this){
            proofs.entrySet().removeIf(e->e.getValue().expires<=now);
            if(proofs.size()>=4096)return;
            proofs.put(hash(token),new Proof(user.getId(),user.getAccessVersion(),user.getUsername(),now+86_400_000));
        }
        response.addHeader("Set-Cookie",ResponseCookie.from(request.isSecure()?HOST_COOKIE:COOKIE,token).path("/").maxAge(86400).httpOnly(true).secure(request.isSecure()).sameSite("Lax").build().toString());
    }
    private static String hash(String token){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));}catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    private record Proof(UUID user,long revision,String username,long expires) { }
}
