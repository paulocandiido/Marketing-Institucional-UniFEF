package com.mkservice.mkoperation.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/** Runs before Spring Security and servlet multipart parsing. This is not upstream DDoS mitigation. */
public final class RequestProtectionFilter extends OncePerRequestFilter {
    private static final long MULTIPART_MAX=1_005_000_000L;
    private static final int JSON_MAX=5*1024*1024;
    private final SessionCapacity sessions;
    private final RequestBudget global=new RequestBudget(1,300,1000),byIp=new RequestBudget(10000,200,800);
    private final RequestBudget api=new RequestBudget(10000,20,80),newSessions=new RequestBudget(10000,2,60);
    private final RequestBudget globalSessions=new RequestBudget(1,5,100);
    private final Semaphore requests=new Semaphore(48),downloads=new Semaphore(4),uploads=new Semaphore(2),publicBodies=new Semaphore(4);
    private final Set<UUID> uploading=new HashSet<>();
    private long reservedTemporaryBytes;
    public RequestProtectionFilter(SessionCapacity sessions){this.sessions=sessions;}
    private static String path(HttpServletRequest request){String p=request.getServletPath();return p.isEmpty()?request.getRequestURI():p;}
    @Override protected boolean shouldNotFilterAsyncDispatch(){return true;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws IOException,ServletException{
        String path=path(request),address=request.getRemoteAddr();
        if(request.isSecure())response.setHeader("Strict-Transport-Security","max-age=31536000 ; includeSubDomains");
        if(address==null||address.length()>128){reject(response,400,SecurityEvents.Event.REQUEST_THROTTLED);return;}
        if(!global.allow("global")||!byIp.allow(address)||path.startsWith("/api/")&&!api.allow(address)){
            reject(response,429,SecurityEvents.Event.REQUEST_THROTTLED);return;
        }
        boolean newCsrf=path.equals("/api/auth/csrf")&&request.getSession(false)==null;
        if(newCsrf&&(!sessions.available()||!globalSessions.allow("sessions")||!newSessions.allow(address))){
            reject(response,503,SecurityEvents.Event.SESSION_CAPACITY);return;
        }
        boolean acquired;
        try{acquired=path.startsWith("/assets/")?requests.tryAcquire(200,java.util.concurrent.TimeUnit.MILLISECONDS):requests.tryAcquire();}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();reject(response,503,SecurityEvents.Event.REQUEST_THROTTLED);return;}
        if(!acquired){reject(response,503,SecurityEvents.Event.REQUEST_THROTTLED);return;}
        boolean upload=false,download=false,publicBody=false;UUID owner=null;long reserved=0;
        try{
            String type=Optional.ofNullable(request.getContentType()).orElse("").toLowerCase(Locale.ROOT);
            boolean unsafe=!Set.of("GET","HEAD","OPTIONS").contains(request.getMethod());
            HttpServletRequest bounded=request;
            if(unsafe&&type.startsWith("multipart/")){
                var session=request.getSession(false);
                Object context=session==null?null:session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
                if(!(context instanceof SecurityContext security)||security.getAuthentication()==null
                        ||!(security.getAuthentication().getPrincipal() instanceof AccessPrincipal principal)){
                    SecurityResponses.write(response,401,"Autenticação necessária.");return;
                }
                if(!security.getAuthentication().isAuthenticated()||security.getAuthentication().getAuthorities().stream()
                        .noneMatch(a->a.getAuthority().equals("ROLE_MARKETING")||a.getAuthority().equals("ROLE_COORDINATION"))){
                    SecurityResponses.write(response,403,"Operação não autorizada.");return;
                }
                // UI sends the CSRF header. Its presence keeps the CSRF filter from parsing multipart parameters.
                // Spring Security still validates its masked value, session and access revision before dispatch.
                String csrf=request.getHeader("X-CSRF-TOKEN");
                if(csrf==null||csrf.isBlank()||csrf.length()>1024){SecurityResponses.write(response,403,"Operação não autorizada.");return;}
                long length=request.getContentLengthLong();
                if(length>MULTIPART_MAX){reject(response,413,SecurityEvents.Event.BODY_REJECTED);return;}
                owner=principal.getUserId();reserved=2*(length<0?MULTIPART_MAX:length)+128L*1024*1024;
                synchronized(this){
                    if(uploading.contains(owner)||!uploads.tryAcquire()){reject(response,429,SecurityEvents.Event.UPLOAD_BUSY);return;}
                    upload=true;
                    if(reservedTemporaryBytes+reserved>4500L*1024*1024
                            ||Files.getFileStore(Path.of(System.getProperty("java.io.tmpdir"))).getUsableSpace()<reservedTemporaryBytes+reserved){
                        reserved=0;reject(response,507,SecurityEvents.Event.UPLOAD_BUSY);return;
                    }
                    reservedTemporaryBytes+=reserved;uploading.add(owner);
                }
            }else if(unsafe){
                var session=request.getSession(false);
                Object context=session==null?null:session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
                boolean authenticated=context instanceof SecurityContext security&&security.getAuthentication()!=null
                        &&security.getAuthentication().isAuthenticated()&&security.getAuthentication().getPrincipal() instanceof AccessPrincipal;
                // Slow anonymous bodies must not occupy the whole application admission budget.
                if(!authenticated){
                    if(!publicBodies.tryAcquire()){reject(response,503,SecurityEvents.Event.REQUEST_THROTTLED);return;}
                    publicBody=true;
                }
                int maximum=type.startsWith("application/x-www-form-urlencoded")?4096:JSON_MAX;
                if(request.getContentLengthLong()>maximum){reject(response,413,SecurityEvents.Event.BODY_REJECTED);return;}
                bounded=type.startsWith("application/x-www-form-urlencoded")?new BoundedFormRequest(request,maximum):new RecoveryRequestBody(request,maximum);
            }
            if(path.startsWith("/api/meta/media/")||path.contains("/media/")){
                if(!downloads.tryAcquire()){reject(response,429,SecurityEvents.Event.REQUEST_THROTTLED);return;}download=true;
            }
            chain.doFilter(bounded,response);
        }catch(IOException error){
            if(!response.isCommitted()){
                if(RequestBodyTooLargeException.causedBy(error))reject(response,413,SecurityEvents.Event.BODY_REJECTED);
                else SecurityResponses.write(response,400,"Confira o formato da solicitação.");
            }else throw error;
        }finally{
            if(publicBody)publicBodies.release();
            if(upload){synchronized(this){if(reserved>0&&uploading.remove(owner))reservedTemporaryBytes-=reserved;uploads.release();}}
            if(download)downloads.release();requests.release();
        }
    }
    private static void reject(HttpServletResponse response,int status,SecurityEvents.Event event)throws IOException{
        SecurityEvents.record(event);if(status==429||status==503)response.setHeader("Retry-After","5");
        SecurityResponses.write(response,status,status==413?"Solicitação excede o limite permitido.":status==507?"Espaço temporário insuficiente. Tente novamente mais tarde.":"Acesso temporariamente ocupado. Tente novamente em instantes.");
    }
}
