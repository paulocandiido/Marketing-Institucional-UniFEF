package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.LoginAttemptLimiter;
import com.mkservice.mkoperation.security.CurrentActor;
import com.mkservice.mkoperation.service.PasswordRecoveryService.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** Direction-authorized deliveries in an encrypted, bounded, single-worker queue. SMTP runs off-request. */
@Service
public class RecoveryMailOutbox {
    private final RecoveryMailSettings settings;private final RecoveryMailTransport transport;
    private final PasswordRecoveryService recovery;private final UserRepository users;private final AuditLogRepository audit;private final CurrentActor actor;
    private final LoginAttemptLimiter limiter=new LoginAttemptLimiter();private final Path directory;private final boolean workerEnabled;
    private final JsonMapper json=JsonMapper.builder().build();private final SecureRandom random=new SecureRandom();
    private final Semaphore worker=new Semaphore(1);
    private final Set<UUID> pendingTransactions=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private java.time.Clock clock=java.time.Clock.systemUTC();
    private final java.util.concurrent.atomic.AtomicBoolean dispatched=new java.util.concurrent.atomic.AtomicBoolean();
    private final java.util.concurrent.ExecutorService executor=java.util.concurrent.Executors.newSingleThreadExecutor(task->{var thread=new Thread(task,"recovery-mail");thread.setDaemon(true);return thread;});
    record Job(UUID id,String kind,String identifier,EmailLink link,PasswordResetNotice notice,long created,long expires,int attempts,long next){
        @Override public String toString(){return "RecoveryMailJob[redacted]";}
    }
    public RecoveryMailOutbox(RecoveryMailSettings settings,RecoveryMailTransport transport,PasswordRecoveryService recovery,
            UserRepository users,AuditLogRepository audit,CurrentActor actor,
            @Value("${mkoperation.recovery-mail.directory:.local/recovery-mail}")String directory,
            @Value("${mkoperation.recovery-mail.worker-enabled:true}")boolean workerEnabled){
        this.settings=settings;this.transport=transport;this.recovery=recovery;this.users=users;this.audit=audit;this.actor=actor;
        this.directory=Path.of(directory).toAbsolutePath().normalize();this.workerEnabled=workerEnabled;
    }
    @Transactional
    public void sendByManagement(UUID userId){
        var issuer=actor.requireManagement();
        if(!settings.enabled())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"O envio por e-mail ainda não está disponível. Use a opção de copiar o link.");
        if(!limiter.allow("recovery-issuer:"+issuer.getId(),"recovery-target:"+userId))throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Muitas solicitações. Aguarde cinco minutos.");
        EmailLink link=recovery.issueForEmail(userId);long now=clock.millis();
        var job=new Job(UUID.randomUUID(),"MANAGEMENT_DELIVERY",null,link,null,now,link.expiresAt().toEpochMilli(),0,now);
        // The file is durable before commit, but this process must not send or discard it before the DB commits.
        pendingTransactions.add(job.id());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCompletion(int status){
                try{if(status!=STATUS_COMMITTED)remove(job);}
                catch(Exception failure){/* A rolled-back link also fails availability checks after restart. */}
                finally{pendingTransactions.remove(job.id());}
            }
        });
        enqueue(job);
    }
    @TransactionalEventListener
    public void changed(PasswordResetNotice notice){
        if(!settings.enabled())return;long now=clock.millis();
        try{enqueue(new Job(UUID.randomUUID(),"NOTICE",null,null,notice,now,now+3600000,0,now));}
        catch(RuntimeException failure){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Não foi possível enfileirar o aviso de alteração de senha. Nenhum segredo foi registrado.");}
    }
    private synchronized void enqueue(Job job){
        try{prepare();clean();if(files().size()>=1000||Files.getFileStore(directory).getUsableSpace()<32L*1024*1024)throw new IllegalStateException();write(job);}
        catch(Exception failure){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível solicitar a recuperação agora. Tente mais tarde ou procure a Direção.");}
    }
    @Scheduled(fixedDelay=5000,initialDelay=10000)
    public void scheduled(){if(settings.enabled()&&workerEnabled&&dispatched.compareAndSet(false,true))executor.execute(()->{try{drain();}finally{dispatched.set(false);}});}
    @jakarta.annotation.PreDestroy public void close(){executor.shutdownNow();}
    public void drain(){
        if(!settings.enabled()||!worker.tryAcquire())return;
        try{
            List<Path> pending; synchronized(this){if(!Files.exists(directory))return;requireDirectory();clean();pending=files();}
            int processed=0;for(Path path:pending){
                Job job=read(path);if(pendingTransactions.contains(job.id())||job.next()>clock.millis())continue;
                if(processed++>=20)break;
                try{
                    if(job.kind().equals("MANAGEMENT_DELIVERY")){
                        if(!recovery.emailLinkAvailable(job.link())){remove(job);continue;}
                        transport.send(job.link().email(),"UniFEF Comunica — Recuperação de senha",
                                "A Direção gerou um link para você redefinir sua senha.\n\nRedefinir senha:\n"+settings.origin()+job.link().recoveryPath()
                                +"\n\nEste link é de uso único e vale por uma hora a partir da emissão. Se não foi você, ignore esta mensagem. Sua senha atual continua válida até a troca.\n\nUniFEF Comunica — Gestão de publicações");
                        record(job.link().userId(),"PASSWORD_RECOVERY_EMAIL_SENT");
                    }else if(job.kind().equals("NOTICE")){
                        var person=users.findById(job.notice().userId());
                        if(person.isEmpty()||!person.get().getEmail().equals(job.notice().email())||person.get().getAccessVersion()!=job.notice().accessVersion()){remove(job);continue;}
                        transport.send(job.notice().email(),"UniFEF Comunica — Senha alterada","Sua senha foi alterada e as sessões anteriores foram encerradas.\n\nSe você não reconhece essa alteração, procure a Direção imediatamente.\n\nAcesse a Central: "+settings.origin()+"/\n\nUniFEF Comunica — Gestão de publicações");
                    }
                    remove(job);
                }catch(Exception failure){
                    int attempts=job.attempts()+1;
                    if(attempts>=3){if(job.link()!=null)record(job.link().userId(),"PASSWORD_RECOVERY_EMAIL_FAILED");remove(job);}
                    else synchronized(this){write(new Job(job.id(),job.kind(),job.identifier(),job.link(),job.notice(),job.created(),job.expires(),attempts,clock.millis()+(attempts==1?30000:120000)));}
                }
            }
        }catch(Exception failure){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Fila de recuperação por e-mail indisponível. Nenhum segredo foi registrado.");}
        finally{worker.release();}
    }
    private void record(UUID user,String action){try{audit.save(new AuditLog(null,action,"USER",user,"Envio de recuperação processado; nenhum token ou endereço registrado."));}catch(Exception ignored){/* Do not resend an email because the audit channel is temporarily unavailable. */}}
    private synchronized void remove(Job job)throws Exception{Files.deleteIfExists(directory.resolve(job.id()+".mail"));}
    private void prepare()throws Exception{if(Files.isSymbolicLink(directory))throw new IllegalStateException();Files.createDirectories(directory);permissions(directory,true);requireDirectory();}
    private void requireDirectory(){if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(directory))throw new IllegalStateException();}
    private List<Path> files()throws Exception{
        var result=new ArrayList<Path>();try(var paths=Files.newDirectoryStream(directory,"*.mail")){for(Path path:paths)if(path.getFileName().toString().matches("[a-f0-9-]{36}\\.mail")&&Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(path))result.add(path);}
        result.sort(Comparator.comparing(path->path.getFileName().toString()));return result;
    }
    private void clean()throws Exception{
        for(Path path:files())try{Job job=read(path);if(job.expires()<=clock.millis())Files.deleteIfExists(path);}catch(Exception invalid){Files.deleteIfExists(path);}
        try(var pending=Files.newDirectoryStream(directory,"pending-*.tmp")){for(Path path:pending)if(!Files.isSymbolicLink(path)&&Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)&&Files.getLastModifiedTime(path).toMillis()<clock.millis()-600000)Files.deleteIfExists(path);}
    }
    private void write(Job job)throws Exception{
        byte[] plain=json.writeValueAsBytes(job);if(plain.length>8192)throw new IllegalStateException();
        Path temporary=Files.createTempFile(directory,"pending-",".tmp");
        try{Files.write(temporary,crypt(job.id(),plain,true));permissions(temporary,false);Files.move(temporary,directory.resolve(job.id()+".mail"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        finally{Arrays.fill(plain,(byte)0);Files.deleteIfExists(temporary);}
    }
    private Job read(Path file)throws Exception{
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(file)||Files.size(file)>16384)throw new IllegalStateException();
        UUID id=UUID.fromString(file.getFileName().toString().replace(".mail",""));byte[] plain=crypt(id,Files.readAllBytes(file),false);
        // Legacy self-service requests/deliveries are discarded after the policy change.
        try{Job job=json.readValue(plain,Job.class);if(!id.equals(job.id())||!Set.of("MANAGEMENT_DELIVERY","NOTICE").contains(job.kind()))throw new IllegalStateException();return job;}finally{Arrays.fill(plain,(byte)0);}
    }
    private byte[] crypt(UUID id,byte[] input,boolean encrypt)throws Exception{
        byte[] key=settings.queueKey();try{var cipher=Cipher.getInstance("AES/GCM/NoPadding");byte[] nonce=new byte[12];
            if(encrypt)random.nextBytes(nonce);else{if(input.length<29)throw new GeneralSecurityException();System.arraycopy(input,0,nonce,0,12);}
            cipher.init(encrypt?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(("unifef:recovery-mail:v1:"+id).getBytes(StandardCharsets.UTF_8));
            byte[] output=encrypt?cipher.doFinal(input):cipher.doFinal(input,12,input.length-12);return encrypt?ByteBuffer.allocate(12+output.length).put(nonce).put(output).array():output;
        }finally{Arrays.fill(key,(byte)0);}
    }
    private static void permissions(Path path,boolean directory)throws Exception{if(Files.getFileStore(path).supportsFileAttributeView("posix"))Files.setPosixFilePermissions(path,PosixFilePermissions.fromString(directory?"rwx------":"rw-------"));}
}



