package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.integration.meta.*;
import com.mkservice.mkoperation.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** A durable claim precedes every external effect. An ambiguous publish is never retried. */
@Service
public class RealPublicationExecutor {
    private final PublicationStore publications;
    private final RealPublicationStore realStore;
    private final MetaConnectionStore connections;
    private final UserRepository users;
    private final InstagramAccountRepository accounts;
    private final AuditLogRepository audit;
    private final RealPublishingSettings settings;
    private final MetaTokenVault vault;
    private final MetaGateway identity;
    private final MetaPublishingGateway gateway;
    private final SignedMediaService media;
    private final TransactionTemplate tx;
    private final boolean worker;
    private final SchedulerHealthService health;
    private final PublicationApprovalPolicy approvalPolicy;
    @PersistenceContext private EntityManager entityManager;

    public RealPublicationExecutor(PublicationStore publications, RealPublicationStore realStore,
            MetaConnectionStore connections, UserRepository users, InstagramAccountRepository accounts,
            AuditLogRepository audit, RealPublishingSettings settings, MetaTokenVault vault, MetaGateway identity,
            MetaPublishingGateway gateway, SignedMediaService media, PlatformTransactionManager manager,
            @Value("${mkoperation.real-publishing.worker-enabled:true}") boolean worker,SchedulerHealthService health,PublicationApprovalPolicy approvalPolicy) {
        this.publications=publications; this.realStore=realStore; this.connections=connections; this.users=users;
        this.accounts=accounts; this.audit=audit; this.settings=settings; this.vault=vault; this.identity=identity;
        this.gateway=gateway; this.media=media; this.worker=worker;this.health=health;
        this.approvalPolicy=approvalPolicy;
        tx=new TransactionTemplate(manager); tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void execute(UUID destinationId) {
        if (!settings.enabled()) { return; }
        Work work=inTransaction(() -> {
            var observed=publications.destination(destinationId,false).orElse(null);
            if (observed==null || !"REAL".equals(observed.executionMode()) || !"SCHEDULED".equals(observed.status())
                    || observed.scheduledAt()==null || observed.scheduledAt().isAfter(Instant.now())) { return null; }
            try {
                Work checked=check(destinationId,null,"SCHEDULED");
                var attempt=realStore.claim(destinationId,checked.connection().revision(),checked.connection().instagramUserId());
                realStore.sending(destinationId);
                log(checked,"REAL_PUBLICATION_CLAIMED");
                return new Work(checked.destination(),checked.publication(),checked.connection(),attempt,checked.images());
            } catch (Blocked blocked) {
                realStore.block(destinationId,blocked.getMessage());
                if (observed.confirmedBy()!=null) {
                    audit.save(new AuditLog(observed.confirmedBy(),"REAL_PUBLICATION_BLOCKED","PUBLICATION",observed.publicationId(),"destination="+destinationId));
                }
                return null;
            }
        });
        if (work==null) { return; }
        try {
            String token=token(work);
            requireIdentity(token,work);
            if(work.publication().format().equals("CAROUSEL")){
                for(var image:work.images()){
                    inTransaction(()->{check(destinationId,work.attempt(),"SENDING");return null;});
                    String child=gateway.createCarouselItem(token,work.connection().instagramUserId(),media.url(destinationId,image.id(),work.attempt().key()));
                    requireContainerId(child);
                    inTransaction(()->{realStore.child(destinationId,work.attempt().key(),image.position(),image.id(),child);return null;});
                }
                inTransaction(()->{realStore.transition(destinationId,work.attempt().key(),"CLAIMED","PREPARING");return null;});
            }else{
                String imageUrl=media.url(destinationId,work.images().get(0).id(),work.attempt().key());
                String container=work.publication().format().equals("REEL")
                        ?gateway.createReel(token,work.connection().instagramUserId(),imageUrl,MetaImageRequirements.caption(work.destination().caption()))
                        :work.publication().format().equals("STORY")
                        ?gateway.createStory(token,work.connection().instagramUserId(),imageUrl)
                        :gateway.createImage(token,work.connection().instagramUserId(),imageUrl,MetaImageRequirements.caption(work.destination().caption()));
                requireContainerId(container);
                inTransaction(() -> { realStore.container(destinationId,work.attempt().key(),container); return null; });
            }
        } catch (Blocked blocked) {
            outcome(work,"SUSPENDED","VALIDATION","AUTHORIZATION_RECHECK",blocked.getMessage());return;
        } catch (MetaGatewayException exception) {
            outcome(work,"FAILED","AUTHORIZATION","META_IDENTITY_"+exception.reason().name(),exception.getMessage());return;
        } catch (MetaPublishingException exception) {
            outcome(work,"FAILED",exception.reason()==MetaPublishingException.Reason.AUTHORIZATION?"AUTHORIZATION":"MEDIA",
                    exception.diagnosticCode("META_MEDIA_"+exception.reason().name()),exception.getMessage());return;
        } catch (RuntimeException exception) {
            // Creating a container is not a public post; no media_publish request has been issued here.
            outcome(work,"FAILED","MEDIA","MEDIA_PREPARATION_INTERNAL_FAILED",
                    "Ocorreu uma falha interna antes do envio final. A Direção deve conferir o diagnóstico da preparação; nenhuma publicação foi solicitada.");
            return;
        }
        continuePending(destinationId);
    }

    public void continuePending(UUID destinationId) {
        if (!settings.enabled()) { return; }
        Work work;
        try {
            work=inTransaction(() -> {
                var attempt=realStore.find(destinationId,false).orElse(null);
                if (attempt==null || !"PREPARING".equals(attempt.state())) { return null; }
                Work checked=check(destinationId,attempt,"SENDING");
                var current=realStore.find(destinationId,true).orElse(null);
                return current!=null && current.key().equals(attempt.key()) && current.state().equals("PREPARING")?checked:null;
            });
        } catch (Blocked blocked) {
            finishBlocked(destinationId,blocked.getMessage()); return;
        }
        if (work==null) { return; }
        boolean readyToPublish=false;
        try {
            if(work.publication().format().equals("CAROUSEL")&&work.attempt().containerId()==null){
                prepareCarousel(work);return;
            }
            var state=gateway.container(token(work),work.attempt().containerId());
            if (state==MetaPublishingGateway.ContainerState.IN_PROGRESS) {
                if (work.attempt().startedAt().plus(Duration.ofMinutes(5)).isBefore(Instant.now())) {
                    outcome(work,"FAILED","MEDIA","META_PREPARATION_TIMEOUT","A mídia não ficou pronta no prazo. Nenhuma publicação foi solicitada.");
                } else { inTransaction(() -> {realStore.checked(destinationId,work.attempt().key());return null;}); }
                return;
            }
            if (state==MetaPublishingGateway.ContainerState.PUBLISHED) {
                outcome(work,"UNKNOWN","RECONCILIATION","META_ALREADY_PUBLISHED","O container indica publicação, mas o identificador da mídia não foi confirmado. Não reenviar."); return;
            }
            if (state!=MetaPublishingGateway.ContainerState.FINISHED) {
                outcome(work,"FAILED","MEDIA","META_MEDIA_REJECTED","O Instagram não aceitou a preparação da mídia. Nenhum envio final foi iniciado."); return;
            }
            requireIdentity(token(work),work);
            boolean claimed=inTransaction(() -> {
                check(destinationId,work.attempt(),"SENDING");
                return realStore.transition(destinationId,work.attempt().key(),"PREPARING","PUBLISHING");
            });
            if (!claimed) { return; }
            readyToPublish=true;
        } catch (Blocked blocked) {
            outcome(work,"SUSPENDED","VALIDATION","AUTHORIZATION_RECHECK",blocked.getMessage());
        } catch (RuntimeException exception) {
            // Container lookup has no posting effect. Preserve the container for a later bounded check.
            inTransaction(() -> {realStore.deferCheck(destinationId,work.attempt().key());return null;});
            if (work.attempt().startedAt().plus(Duration.ofMinutes(5)).isBefore(Instant.now())) {
                outcome(work,"FAILED","MEDIA","META_STATUS_UNAVAILABLE","Não foi possível validar o container. Nenhum envio final foi iniciado.");
            }
        }
        if(readyToPublish){publish(work);}
    }

    private void publish(Work work) {
        UUID id=work.destination().id();
        try {
            MetaPublishingGateway.PublishedMedia published=inTransaction(() -> {
                Work current=check(id,work.attempt(),"SENDING");
                var attempt=realStore.find(id,true).orElseThrow(Blocked::new);
                if (!attempt.key().equals(work.attempt().key()) || !"PUBLISHING".equals(attempt.state())) { throw new Blocked(); }
                // Locks serialize the final dispatch against committed revocation, suspension and disconnection.
                var result=gateway.publish(token(current),current.connection().instagramUserId(),attempt.containerId());
                if (result==null || result.mediaId()==null || !result.mediaId().matches("[0-9]{1,100}")) {
                    throw new MetaPublishingException(MetaPublishingException.Reason.UNKNOWN_OUTCOME);
                }
                realStore.published(attempt,result.mediaId(),safePermalink(result.permalink()));
                log(current,"REAL_PUBLICATION_CONFIRMED");
                return result;
            });
            // A missing optional permalink must never turn an acknowledged post into a retryable failure.
            try {
                var receipt=gateway.receipt(token(work),published.mediaId());
                if (receipt!=null && published.mediaId().equals(receipt.mediaId())
                        && (receipt.username()==null || receipt.username().equalsIgnoreCase(work.destination().username()))) {
                    inTransaction(() -> {realStore.permalink(id,published.mediaId(),safePermalink(receipt.permalink()));return null;});
                }
            } catch (RuntimeException ignored) { /* The persistent Meta media ID is already the receipt. */ }
        } catch (Blocked blocked) {
            outcome(work,"SUSPENDED","PUBLISHING","AUTHORIZATION_RECHECK",blocked.getMessage());
        } catch (MetaPublishingException exception) {
            boolean definite=exception.reason()==MetaPublishingException.Reason.REJECTED
                    || exception.reason()==MetaPublishingException.Reason.AUTHORIZATION;
            outcome(work,definite?"FAILED":"UNKNOWN","PUBLISHING",exception.diagnosticCode(definite?"META_REJECTED":"META_RESULT_UNKNOWN"),
                    definite?exception.getMessage():"A Meta pode ter recebido o envio. Não reenviar até confirmar o resultado.");
        } catch (RuntimeException exception) {
            outcome(work,"UNKNOWN","PUBLISHING","META_RESULT_UNKNOWN","O resultado do envio não foi confirmado. Não reenviar.");
        }
    }

    private Work check(UUID id,RealPublicationStore.Attempt expected,String status) {
        var observed=publications.destination(id,false).orElseThrow(Blocked::new);
        if (observed.confirmedBy()==null) { throw new Blocked(); }
        var user=users.findLockedById(observed.confirmedBy()).orElseThrow(Blocked::new);
        entityManager.refresh(user,LockModeType.PESSIMISTIC_WRITE);
        var publication=publications.publication(observed.publicationId(),true).orElseThrow(Blocked::new);
        accounts.findLockedById(observed.accountId()).orElseThrow(Blocked::new);
        var destination=publications.destination(id,true).orElseThrow(Blocked::new);
        if (!"REAL".equals(destination.executionMode()) || !status.equals(destination.status()) || !destination.current()
                || !destination.eligible() || !settings.allowedUsername(destination.username())
                || !user.isActive() || !user.canPublish()
                || !Long.valueOf(user.getAccessVersion()).equals(destination.confirmedAccessVersion())
                || !Long.valueOf(user.getPublishingVersion()).equals(destination.confirmedPublishingVersion())
                || !Long.valueOf(publication.revision()).equals(destination.confirmedRevision())
                || destination.revision()!=publication.revision() || !approvalPolicy.valid(destination,publication)
                || !settings.allowedFormat(publication.format()) || publications.scheduledExecution(id)&&!settings.schedulingEnabled()
                || publications.realReceipt(id).isPresent()
                || publications.unresolved(destination.username(),destination.fingerprint(),id,"REAL")
                || publications.duplicate(destination.username(),destination.fingerprint(),id,"REAL") && !destination.duplicateAcknowledged()) { throw new Blocked(); }
        var connection=connections.find(destination.accountId(),true).orElseThrow(Blocked::new);
        if (!connection.status(true,destination.username(),true).equals("CONNECTED")
                || !connection.scopes().containsAll(MetaSettings.requiredScopes())
                || expected!=null && (connection.revision()!=expected.connectionRevision()
                    || !connection.instagramUserId().equals(expected.instagramUserId()))) { throw new Blocked(); }
        var images=publications.media(publication.id(),publication.revision(),true);
        try { MediaSanitizer.validateRealPublication(publication.format(),images); MetaImageRequirements.caption(destination.caption()); }
        catch (RuntimeException exception) { throw new Blocked("Confira o formato, a mídia e a legenda antes de confirmar novamente."); }
        return new Work(destination,publication,connection,expected,images);
    }

    private void requireIdentity(String token,Work work) {
        var actual=identity.identity(token);
        if (actual==null || !work.connection().instagramUserId().equals(actual.userId()) || actual.username()==null
                || !work.destination().username().equals(actual.username().toLowerCase(Locale.ROOT))) { throw new Blocked(); }
        if(work.publication().format().equals("STORY")&&!"BUSINESS".equalsIgnoreCase(actual.accountType())){
            throw new Blocked("A publicação de Story exige uma conta profissional do tipo Empresa. Revise a conta e autorize novamente.");
        }
    }
    private void prepareCarousel(Work work){
        var children=realStore.children(work.destination().id(),work.attempt().key());
        if(children.size()!=work.images().size()){throw new Blocked("A preparação do carrossel está incompleta. Revise antes de reenviar.");}
        boolean waiting=false;
        for(int i=0;i<children.size();i++){
            var child=children.get(i);
            if(child.position()!=i||!child.mediaId().equals(work.images().get(i).id())){throw new Blocked();}
            var state=gateway.container(token(work),child.containerId());
            if(state==MetaPublishingGateway.ContainerState.IN_PROGRESS){waiting=true;}
            else if(state!=MetaPublishingGateway.ContainerState.FINISHED){
                outcome(work,"FAILED","MEDIA","META_CAROUSEL_ITEM_REJECTED","O Instagram não preparou a imagem "+(i+1)+" do carrossel. Nenhum envio final foi iniciado.");return;
            }
        }
        if(waiting){
            if(work.attempt().startedAt().plus(Duration.ofMinutes(5)).isBefore(Instant.now())){
                outcome(work,"FAILED","MEDIA","META_PREPARATION_TIMEOUT","As imagens do carrossel não ficaram prontas no prazo. Nenhuma publicação foi solicitada.");
            }else{inTransaction(()->{realStore.checked(work.destination().id(),work.attempt().key());return null;});}
            return;
        }
        boolean claimed=inTransaction(()->{
            check(work.destination().id(),work.attempt(),"SENDING");
            var current=realStore.find(work.destination().id(),true).orElseThrow(Blocked::new);
            return current.key().equals(work.attempt().key())&&current.containerId()==null&&realStore.transition(work.destination().id(),work.attempt().key(),"PREPARING","ASSEMBLING");
        });
        if(!claimed){return;}
        try{
            requireIdentity(token(work),work);
            String container=gateway.createCarousel(token(work),work.connection().instagramUserId(),children.stream().map(RealPublicationStore.CarouselItem::containerId).toList(),MetaImageRequirements.caption(work.destination().caption()));
            requireContainerId(container);
            inTransaction(()->{realStore.container(work.destination().id(),work.attempt().key(),container);return null;});
        }catch(MetaPublishingException exception){
            outcome(work,"FAILED",exception.reason()==MetaPublishingException.Reason.AUTHORIZATION?"AUTHORIZATION":"MEDIA",
                    exception.diagnosticCode("META_CAROUSEL_"+exception.reason().name()),exception.getMessage());return;
        }catch(RuntimeException exception){
            outcome(work,"FAILED","MEDIA","META_CAROUSEL_PREPARATION_FAILED","Não foi possível concluir a preparação do carrossel. Nenhum envio final foi iniciado.");return;
        }
        continuePending(work.destination().id());
    }
    private static void requireContainerId(String id){
        if(id==null||!id.matches("[0-9]{1,100}")){throw new MetaPublishingException(MetaPublishingException.Reason.REJECTED);}
    }
    private String token(Work work) { return vault.decrypt(work.destination().accountId(),work.connection().instagramUserId(),work.connection().ciphertext()); }
    private void finishBlocked(UUID id,String message) {
        inTransaction(() -> {lockOutcome(id);var a=realStore.find(id,true).orElse(null);if(a!=null && !a.state().equals("PUBLISHING")){realStore.outcome(id,a.key(),"SUSPENDED","VALIDATION","AUTHORIZATION_RECHECK",message);}return null;});
    }
    private void outcome(Work work,String state,String stage,String code,String message) {
        inTransaction(() -> {lockOutcome(work.destination().id());if(realStore.outcome(work.destination().id(),work.attempt().key(),state,stage,code,message)){log(work,"REAL_PUBLICATION_"+state);}return null;});
    }
    private void lockOutcome(UUID id){
        var d=publications.destination(id,false).orElse(null);
        if(d==null){return;}
        if(d.confirmedBy()!=null){users.findLockedById(d.confirmedBy());}
        publications.publication(d.publicationId(),true);
        accounts.findLockedById(d.accountId());
        publications.destination(id,true);
    }
    // pending() bounds the fast initial window and backs off slow or unavailable preparations.
    @Scheduled(initialDelay=5000,fixedDelay=5000)
    public void poll() { if(settings.enabled()&&worker){for(UUID id:realStore.pending()){try{continuePending(id);}catch(RuntimeException ignored){/* Durable state remains closed. */}}} }
    @Scheduled(initialDelay=5000,fixedDelay=5000)
    public void processDue(){
        if(settings.enabled()&&settings.schedulingEnabled()&&worker){int failures=0;for(UUID id:publications.dueReal()){try{execute(id);}catch(RuntimeException ignored){failures++;/* Claim is durable; never repeat an ambiguous final dispatch. */}}health.completed("REAL",failures);}
    }
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterrupted() {
        if(!settings.enabled()||!worker){return;}
        for(UUID id:realStore.interrupted()){
            inTransaction(() -> {lockOutcome(id);var a=realStore.find(id,true).orElse(null);if(a!=null){boolean uncertain=a.state().equals("PUBLISHING");realStore.outcome(id,a.key(),uncertain?"UNKNOWN":"FAILED",uncertain?"PUBLISHING":"MEDIA","PROCESS_INTERRUPTED",uncertain?"Envio interrompido; o resultado exige reconciliação. Não reenviar.":"Preparação interrompida antes do envio final.");}return null;});
        }
    }
    private void log(Work work,String action) { audit.save(new AuditLog(work.destination().confirmedBy(),action,"PUBLICATION",work.publication().id(),"destination="+work.destination().id()+";mode=REAL;revision="+work.publication().revision())); }
    private <T> T inTransaction(Supplier<T> body) { return tx.execute(ignored -> body.get()); }
    private static String safePermalink(String value) {
        if(value==null){return null;}try{var uri=java.net.URI.create(value);return "https".equals(uri.getScheme())&&Set.of("www.instagram.com","instagram.com").contains(uri.getHost())&&uri.getUserInfo()==null?uri.toString():null;}catch(IllegalArgumentException exception){return null;}
    }
    private record Work(PublicationStore.Destination destination,PublicationStore.Publication publication,
            MetaConnectionStore.Connection connection,RealPublicationStore.Attempt attempt,java.util.List<PublicationStore.Media> images) { }
    private static final class Blocked extends RuntimeException {
        Blocked(){this("O acesso, o perfil, a conexão ou a aprovação mudou. Revise e confirme novamente.");}
        Blocked(String message){super(message);}
    }
}
