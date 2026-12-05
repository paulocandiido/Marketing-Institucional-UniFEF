package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.domain.UsernamePolicy;
import com.mkservice.mkoperation.dto.UserInvitationDtos.*;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.UserInvitationStore;
import com.mkservice.mkoperation.repository.UserInvitationStore.Invitation;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.CurrentActor;
import com.mkservice.mkoperation.security.PasswordPolicy;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class UserInvitationService {
    private final UserRepository users;
    private final UserInvitationStore invitations;
    private final AuditLogRepository audit;
    private final AccessService access;
    private final CurrentActor actor;
    private final PasswordEncoder encoder;
    private final EntityManager entities;
    private final ApplicationEventPublisher events;
    private final boolean localDemo;
    private final SecureRandom random=new SecureRandom();

    public UserInvitationService(UserRepository users, UserInvitationStore invitations, AuditLogRepository audit,
            AccessService access, CurrentActor actor, PasswordEncoder encoder, EntityManager entities,
            ApplicationEventPublisher events, Environment environment) {
        this.users=users;this.invitations=invitations;this.audit=audit;this.access=access;this.actor=actor;
        this.encoder=encoder;this.entities=entities;this.events=events;
        this.localDemo=environment.acceptsProfiles(Profiles.of("local-demo"));
    }

    public Issued create(CreateRequest request) {
        User issuer=actor.requireManagement();
        String username=UsernamePolicy.requireValid(request.username());
        String email=request.email().strip().toLowerCase(Locale.ROOT);
        Set<UUID> courses=request.courseIds()==null?Set.of():request.courseIds();
        if(courses.stream().anyMatch(Objects::isNull) || request.role()==Role.COORDINATION&&courses.isEmpty()
                || request.role()!=Role.COORDINATION&&!courses.isEmpty()
                || request.role()!=Role.MARKETING&&request.canPublish()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Confira a área, os cursos e a permissão de publicar.");
        }
        if(users.existsByUsername(username)||users.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Usuário ou e-mail já cadastrado.");
        }
        User user=new User(request.name(),username,email,request.role(),encoder.encode(secret()));
        user.requireInitialActivation();
        users.saveAndFlush(user);
        audit.save(new AuditLog(issuer.getId(),"USER_CREATED","USER",user.getId(),"Cadastro aguardando ativação."));
        if(request.role()==Role.COORDINATION)access.replaceUserCourses(user.getId(),courses);
        if(request.canPublish())access.changePublishingPermissions(user.getId(),true,false);
        return issue(user,issuer,"USER_ACTIVATION_LINK_ISSUED");
    }

    public Issued reissue(UUID userId) {
        User issuer=actor.requireManagement();
        User user=users.findLockedById(userId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Usuário não encontrado."));
        if(!user.isActive()||!user.isActivationPending()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Novo link disponível apenas para contas ativas que aguardam ativação.");
        }
        return issue(user,issuer,"USER_ACTIVATION_LINK_REISSUED");
    }

    public Preview inspect(String token) {
        var invitation=validInvitation(token);
        var user=lockedRecipient(invitation);
        validIssuer(invitation.issuerId(),invitation.issuerVersion());
        return new Preview(user.getName(),user.getUsername());
    }

    public void activate(ActivateRequest request) {
        var invitation=validInvitation(request.token());
        var user=lockedRecipient(invitation);
        validIssuer(invitation.issuerId(),invitation.issuerVersion());
        try { PasswordPolicy.validate(request.password(),localDemo); }
        catch(IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,ex instanceof PasswordPolicy.CommonPasswordException ? "Escolha uma senha menos comum." : "Senha fora da política de segurança.");
        }
        if(!Objects.equals(request.password(),request.passwordConfirmation())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"As senhas não conferem.");
        }
        if(!invitations.consume(user.getId(),invitation.hash(),Instant.now()))throw invalid();
        user.completeInitialActivation(encoder.encode(request.password()));
        users.saveAndFlush(user);
        audit.save(new AuditLog(user.getId(),"USER_ACCOUNT_ACTIVATED","USER",user.getId(),"Conta ativada por link de uso único."));
        events.publishEvent(new AccessRevokedEvent(user.getId()));
    }

    private Issued issue(User user, User issuer, String action) {
        validIssuer(issuer.getId(),issuer.getAccessVersion());
        String token=secret();
        Instant now=Instant.now(),expires=now.plus(Duration.ofHours(24));
        invitations.issue(user.getId(),hash(token),issuer.getId(),user.getAccessVersion(),issuer.getAccessVersion(),now,expires);
        audit.save(new AuditLog(issuer.getId(),action,"USER",user.getId(),"Link de ativação emitido com validade de 24 horas."));
        return new Issued(user.getId(),"/#/activate?token="+token,expires);
    }

    private Invitation validInvitation(String token) {
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))throw invalid();
        Invitation invitation=invitations.find(hash(token)).orElseThrow(UserInvitationService::invalid);
        if(invitation.usedAt()!=null||!invitation.expiresAt().isAfter(Instant.now()))throw invalid();
        return invitation;
    }

    private User lockedRecipient(Invitation invitation) {
        User user=users.findLockedById(invitation.userId()).orElseThrow(UserInvitationService::invalid);
        // Reload after waiting for the recipient lock: reissue or another activation may have committed.
        Invitation current=invitations.find(invitation.hash()).orElseThrow(UserInvitationService::invalid);
        if(!user.isActive()||!user.isActivationPending()||user.getAccessVersion()!=current.userVersion()
                ||current.usedAt()!=null||!current.expiresAt().isAfter(Instant.now()))throw invalid();
        return user;
    }

    private void validIssuer(UUID issuerId, long version) {
        User issuer=users.findById(issuerId).orElseThrow(UserInvitationService::invalid);
        entities.refresh(issuer,LockModeType.PESSIMISTIC_WRITE);
        if(!issuer.hasSystemAccess()||issuer.getRole()!=Role.MANAGEMENT||issuer.getAccessVersion()!=version)throw invalid();
    }

    private String secret() { byte[] bytes=new byte[32];random.nextBytes(bytes);return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    private static String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))); }
        catch(NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA-256 unavailable",ex); }
    }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Link inválido, expirado ou já utilizado. Peça um novo à Direção."); }
}
