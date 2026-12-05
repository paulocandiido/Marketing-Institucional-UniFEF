package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.PublicationStore;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Applies the configured policy to outstanding work; completed/ambiguous sends remain historical. */
@Component
public class PublicationApprovalPolicyUpdate implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PublicationStore store;
    private final PublicationApprovalPolicy policy;
    private final AuditLogRepository audit;
    public PublicationApprovalPolicyUpdate(JdbcTemplate jdbc,PublicationStore store,PublicationApprovalPolicy policy,AuditLogRepository audit){
        this.jdbc=jdbc;this.store=store;this.policy=policy;this.audit=audit;
    }
    @Override @Transactional
    public void run(ApplicationArguments arguments){
        var ids=jdbc.queryForList("SELECT DISTINCT publication_id FROM publication_destinations WHERE current AND status NOT IN ('PUBLISHED','SIMULATED','UNKNOWN','SENDING') ORDER BY publication_id",UUID.class);
        for(UUID id:ids){
            var publication=store.publication(id,true).orElseThrow();
            for(var destination:store.destinations(id)){
                if(Set.of("PUBLISHED","SIMULATED","UNKNOWN","SENDING").contains(destination.status()))continue;
                String required=policy.required(publication,destination);
                if(required.equals(destination.requiredApprover()))continue;
                // Keep the original approver, decision reason and timestamps as historical evidence.
                // Existing confirmations cannot silently become a new authorization after a policy change.
                jdbc.update("UPDATE publication_destinations SET required_approver=?,approval=?,status=CASE WHEN status='SCHEDULED' THEN 'SUSPENDED' WHEN status IN ('READY','PENDING_APPROVAL') THEN ? ELSE status END,confirmed_revision=NULL,problem=CASE WHEN status='SCHEDULED' THEN 'Regras de aprovação alteradas. Revise e confirme novamente.' ELSE problem END WHERE id=?",
                        required,required.equals("NONE")?"NOT_REQUIRED":"PENDING",required.equals("NONE")?"READY":destination.approvalRequestedBy()==null?"DRAFT":"PENDING_APPROVAL",destination.id());
                audit.save(new AuditLog(null,"APPROVAL_POLICY_UPDATED","PUBLICATION",id,"destination="+destination.id()+";revision="+publication.revision()+";previousRequired="+destination.requiredApprover()+";required="+required+";previousApproval="+destination.approval()+";previousStatus="+destination.status()));
            }
        }
    }
}
