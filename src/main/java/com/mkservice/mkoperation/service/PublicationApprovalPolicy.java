package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.repository.PublicationStore.Destination;
import com.mkservice.mkoperation.repository.PublicationStore.Publication;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PublicationApprovalPolicy {
    private final boolean institutionalRequired;

    public PublicationApprovalPolicy(@Value("${mkoperation.approvals.institutional-required:false}") boolean institutionalRequired) {
        this.institutionalRequired=institutionalRequired;
    }
    public boolean institutionalRequired(){return institutionalRequired;}
    public String required(String type,String origin,UUID source,UUID destination,boolean optional){
        if("INSTITUTIONAL".equals(type))return institutionalRequired?"MANAGEMENT":"NONE";
        if("COORDINATION".equals(origin))return Objects.equals(source,destination)?"NONE":"COORDINATION";
        return optional?"COORDINATION":"NONE";
    }
    public String required(Publication publication,Destination destination){
        return required(destination.accountType(),publication.originRole(),publication.sourceCourseId(),destination.courseId(),
                "COORDINATION".equals(destination.requiredApprover()));
    }
    public boolean valid(Destination destination,Publication publication){
        // A coordinator's draft must reach Marketing even when no approval is required.
        return (!"COORDINATION".equals(publication.originRole())||destination.approvalRequestedBy()!=null)
                &&required(publication,destination).equals(destination.requiredApprover())
                &&PublicationWorkflow.validApproval(destination,publication.revision());
    }
}
