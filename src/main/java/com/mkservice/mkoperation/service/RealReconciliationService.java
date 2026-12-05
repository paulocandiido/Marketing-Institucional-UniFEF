package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.integration.meta.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.CurrentActor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class RealReconciliationService {
    private final CurrentActor actor;private final UserRepository users;private final EntityManager entities;
    private final PublicationStore publications;private final RealPublicationStore real;private final MetaConnectionStore connections;
    private final MetaTokenVault vault;private final MetaGateway identity;private final MetaPublishingGateway gateway;
    private final RealPublishingSettings settings;private final AuditLogRepository audit;
    public RealReconciliationService(CurrentActor actor,UserRepository users,EntityManager entities,PublicationStore publications,
            RealPublicationStore real,MetaConnectionStore connections,MetaTokenVault vault,MetaGateway identity,
            MetaPublishingGateway gateway,RealPublishingSettings settings,AuditLogRepository audit){
        this.actor=actor;this.users=users;this.entities=entities;this.publications=publications;this.real=real;
        this.connections=connections;this.vault=vault;this.identity=identity;this.gateway=gateway;this.settings=settings;this.audit=audit;
    }
    public record Request(Long revision,String mediaId,String confirmation) { }
    public record Evidence(String username,String mediaId,String permalink,String caption,String format,Instant publishedAt) { }
    public List<Evidence> candidates(UUID destinationId,Long revision){
        User user=actor.requireUser();if(!user.canPublish())throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Conferência restrita ao Marketing habilitado.");
        var d=publications.destination(destinationId,false).orElseThrow(RealReconciliationService::blocked);
        var p=publications.publication(d.publicationId(),false).orElseThrow(RealReconciliationService::blocked);
        var attempt=real.find(destinationId,false).orElseThrow(RealReconciliationService::blocked);
        if(!settings.enabled()||!settings.allowedUsername(d.username())||!d.current()||!d.executionMode().equals("REAL")||!d.status().equals("UNKNOWN")
                ||!attempt.state().equals("UNKNOWN")||attempt.containerId()==null||revision==null||revision!=p.revision()||p.revision()!=d.revision())throw blocked();
        var connection=connections.find(d.accountId(),false).orElseThrow(RealReconciliationService::blocked);
        if(!connection.status(true,d.username(),true).equals("CONNECTED")||!connection.instagramUserId().equals(attempt.instagramUserId()))throw blocked();
        String token=vault.decrypt(d.accountId(),connection.instagramUserId(),connection.ciphertext());
        try{
            var actual=identity.identity(token);
            if(actual==null||!attempt.instagramUserId().equals(actual.userId())||!d.username().equalsIgnoreCase(actual.username())
                    ||gateway.container(token,attempt.containerId())!=MetaPublishingGateway.ContainerState.PUBLISHED)throw blocked();
            var media=gateway.recent(token,connection.instagramUserId(),p.format().equals("STORY"),attempt.startedAt().minusSeconds(300));
            return media.stream().limit(25).filter(m->m.mediaId()!=null&&m.mediaId().matches("[0-9]{1,100}")
                    &&d.username().equalsIgnoreCase(m.username())&&m.timestamp()!=null&&!m.timestamp().isBefore(attempt.startedAt().minusSeconds(300))
                    &&!m.timestamp().isAfter(attempt.startedAt().plusSeconds(86400))&&safePermalink(m.permalink())!=null
                    &&(p.format().equals("STORY")||Objects.equals(d.caption(),Objects.requireNonNullElse(m.caption(),""))))
                    .map(m->new Evidence(d.username(),m.mediaId(),safePermalink(m.permalink()),m.caption(),p.format(),m.timestamp())).toList();
        }catch(MetaPublishingException ex){throw blocked();}
    }
    public Evidence verify(UUID destinationId,Request request,boolean confirm){
        User initial=actor.requireUser();long version=initial.getAccessVersion();
        User user=users.findLockedById(initial.getId()).orElseThrow(RealReconciliationService::blocked);entities.refresh(user,LockModeType.PESSIMISTIC_WRITE);
        if(!user.hasSystemAccess()||!user.canPublish()||user.getAccessVersion()!=version)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Conferência restrita ao Marketing habilitado.");
        if(request.mediaId()==null||!request.mediaId().matches("[0-9]{1,100}")||confirm&&!"CONFIRMAR".equals(request.confirmation()))throw blocked();
        var observed=publications.destination(destinationId,false).orElseThrow(RealReconciliationService::blocked);
        var p=publications.publication(observed.publicationId(),true).orElseThrow(RealReconciliationService::blocked);
        var d=publications.destination(destinationId,true).orElseThrow(RealReconciliationService::blocked);
        var attempt=real.find(destinationId,true).orElseThrow(RealReconciliationService::blocked);
        if(!settings.enabled()||!settings.allowedUsername(d.username())||!d.current()||!d.executionMode().equals("REAL")
                ||!d.status().equals("UNKNOWN")||!attempt.state().equals("UNKNOWN")||attempt.containerId()==null
                ||request.revision()==null||request.revision()!=p.revision()||d.revision()!=p.revision()
                ||real.receiptAssigned(request.mediaId()))throw blocked();
        var connection=connections.find(d.accountId(),true).orElseThrow(RealReconciliationService::blocked);
        if(!connection.status(true,d.username(),true).equals("CONNECTED")||!connection.instagramUserId().equals(attempt.instagramUserId()))throw blocked();
        var token=vault.decrypt(d.accountId(),connection.instagramUserId(),connection.ciphertext());
        MetaPublishingGateway.PublishedMedia receipt;
        try{
            var profile=identity.identity(token);
            if(profile==null||!attempt.instagramUserId().equals(profile.userId())||!d.username().equalsIgnoreCase(profile.username())
                    ||gateway.container(token,attempt.containerId())!=MetaPublishingGateway.ContainerState.PUBLISHED)throw blocked();
            receipt=gateway.receipt(token,request.mediaId());
        }catch(MetaPublishingException ex){throw blocked();}
        boolean format=receipt!=null&&switch(p.format()){
            case "POST"->"IMAGE".equals(receipt.mediaType())&&"FEED".equals(receipt.productType());
            case "CAROUSEL"->"CAROUSEL_ALBUM".equals(receipt.mediaType())&&"FEED".equals(receipt.productType());
            case "REEL"->"VIDEO".equals(receipt.mediaType())&&"REELS".equals(receipt.productType());
            case "STORY"->"STORY".equals(receipt.productType());default->false;
        };
        if(!format||!request.mediaId().equals(receipt.mediaId())||!d.username().equalsIgnoreCase(receipt.username())
                ||receipt.timestamp()==null||receipt.timestamp().isBefore(attempt.startedAt().minusSeconds(300))
                ||receipt.timestamp().isAfter(attempt.startedAt().plusSeconds(86400))||receipt.timestamp().isAfter(Instant.now().plusSeconds(300))
                ||!p.format().equals("STORY")&&!Objects.equals(d.caption(),Objects.requireNonNullElse(receipt.caption(),"")))throw blocked();
        String permalink=safePermalink(receipt.permalink());
        if(permalink==null)throw blocked();
        if(confirm){
            if(!real.reconcile(attempt,receipt.mediaId(),permalink,receipt.timestamp()))throw blocked();
            audit.save(new AuditLog(user.getId(),"REAL_PUBLICATION_RECONCILED","PUBLICATION",p.id(),"destination="+d.id()+";media="+receipt.mediaId()+";revision="+p.revision()+";human-confirmed=true"));
        }
        return new Evidence(d.username(),receipt.mediaId(),permalink,receipt.caption(),p.format(),receipt.timestamp());
    }
    private static String safePermalink(String value){
        if(value==null)return null;try{var uri=java.net.URI.create(value);return "https".equals(uri.getScheme())&&Set.of("instagram.com","www.instagram.com").contains(uri.getHost())&&uri.getUserInfo()==null&&uri.getFragment()==null&&(uri.getPort()==-1||uri.getPort()==443)&&!uri.getPath().equals("/")?uri.toString():null;}catch(RuntimeException ex){return null;}
    }
    private static ResponseStatusException blocked(){return new ResponseStatusException(HttpStatus.CONFLICT,"Não foi possível comprovar este envio. Confira conta, publicação e conexão. O resultado continua desconhecido e o reenvio permanece bloqueado.");}
}
