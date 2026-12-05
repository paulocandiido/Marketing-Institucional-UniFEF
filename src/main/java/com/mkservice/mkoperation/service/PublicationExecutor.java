package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.repository.*;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** A destination is one transaction. No network or Instagram client exists in this adapter. */
@Service
public class PublicationExecutor {
    private final PublicationStore store;
    private final UserRepository users;
    private final InstagramAccountRepository accounts;
    private final AuditLogRepository audit;
    private final boolean simulation;
    private final PublicationApprovalPolicy approvalPolicy;
    public PublicationExecutor(PublicationStore store,UserRepository users,InstagramAccountRepository accounts,
            AuditLogRepository audit,@Value("${mkoperation.simulation.enabled:false}")boolean simulation,PublicationApprovalPolicy approvalPolicy) {
        this.store=store;this.users=users;this.accounts=accounts;this.audit=audit;this.simulation=simulation;
        this.approvalPolicy=approvalPolicy;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void execute(UUID destinationId) {
        if(!simulation){return;}
        var snapshot=store.destination(destinationId,false).orElse(null);
        if(snapshot==null||snapshot.confirmedBy()==null||!snapshot.executionMode().equals("SIMULATION")){return;}
        // This lock serializes a single attempt against user/permission revocation.
        var publisher=users.findLockedById(snapshot.confirmedBy()).orElse(null);
        var publication=store.publication(snapshot.publicationId(),true).orElse(null);
        var d=store.destination(destinationId,true).orElse(null);
        if(publication==null||d==null||!d.current()||!d.status().equals("SCHEDULED")
                ||d.scheduledAt()==null||d.scheduledAt().isAfter(Instant.now())
                ||!Objects.equals(d.confirmedBy(),snapshot.confirmedBy())){return;}
        accounts.findLockedById(d.accountId());
        // Refresh metadata after waiting for account activation/deactivation.
        d=store.destination(destinationId,false).orElseThrow();
        String reason=null;
        if(publisher==null||!publisher.isActive()||!publisher.canPublish()
                ||!Objects.equals(d.confirmedAccessVersion(),publisher.getAccessVersion())
                ||!Objects.equals(d.confirmedPublishingVersion(),publisher.getPublishingVersion())) {
            reason="Acesso ou permissão do publicador foi retirado. É necessária nova confirmação.";
        } else if(d.revision()!=publication.revision()||!Objects.equals(d.confirmedRevision(),publication.revision())
                ||!approvalPolicy.valid(d,publication)) {
            reason="O conteúdo ou a aprovação foi alterado. Solicite revisão e confirme novamente.";
        } else if(!d.eligible()) {reason="O perfil ou curso está indisponível.";}
        else if(store.unresolved(d.username(),d.fingerprint(),d.id())) {reason="Há um resultado desconhecido para este conteúdo no perfil. Reconcilie antes de tentar novamente.";}
        else if(store.duplicate(d.username(),d.fingerprint(),d.id())&&!d.duplicateAcknowledged()) {reason="Conteúdo repetido detectado. Confirme o alerta antes de enviar.";}
        if(reason!=null){
            store.result(d.id(),"SUSPENDED",null,"VALIDATION","AUTHORIZATION_RECHECK",reason,false);
            audit.save(new AuditLog(d.confirmedBy(),"SCHEDULED_DESTINATION_BLOCKED","PUBLICATION",publication.id(),"destination="+d.id()));return;
        }
        if(d.simulationOutcome().equals("FAILURE")) {
            store.result(d.id(),"FAILED",null,"PUBLISHING","SIMULATED_FAILURE","Falha controlada no adaptador local. Confira o destino e repita somente as falhas.",true);
        } else {
            UUID receipt=store.receipt(d.id());
            boolean unknown=d.simulationOutcome().equals("UNKNOWN");
            store.result(d.id(),unknown?"UNKNOWN":"SIMULATED",unknown?null:receipt,"PUBLISHING",
                    unknown?"SIMULATED_TIMEOUT":"SIMULATED_SUCCESS",
                    unknown?"Resultado desconhecido na simulação. Reconcilie antes de tentar novamente.":"Envio simulado concluído; nenhum conteúdo foi publicado no Instagram.",true);
        }
        audit.save(new AuditLog(publisher.getId(),"DESTINATION_SIMULATION_ATTEMPTED","PUBLICATION",publication.id(),"destination="+d.id()+";revision="+publication.revision()+";mode=SIMULATION"));
    }
}
