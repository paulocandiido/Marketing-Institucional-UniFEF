package com.mkservice.mkoperation.service;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PublicationApprovalPolicyTest {
    @Test void directionApprovalIsDisabledAndCanBeExplicitlyReinstated(){
        var disabled=new PublicationApprovalPolicy(false);var enabled=new PublicationApprovalPolicy(true);
        for(String origin:new String[]{"MARKETING","COORDINATION"}){
            assertEquals("NONE",disabled.required("INSTITUTIONAL",origin,UUID.randomUUID(),null,true));
            assertEquals("MANAGEMENT",enabled.required("INSTITUTIONAL",origin,UUID.randomUUID(),null,false));
        }
    }
    @Test void coordinationCannotOptOutOfAnotherCoursesApprovalOrRequestSelfApproval(){
        UUID origin=UUID.randomUUID(),other=UUID.randomUUID();
        for(boolean flag:new boolean[]{false,true}){
            var policy=new PublicationApprovalPolicy(flag);
            assertEquals("NONE",policy.required("COURSE","COORDINATION",origin,origin,true));
            assertEquals("COORDINATION",policy.required("COURSE","COORDINATION",origin,other,false));
            assertEquals("NONE",policy.required("COURSE","MARKETING",null,other,false));
            assertEquals("COORDINATION",policy.required("COURSE","MARKETING",null,other,true));
        }
    }
}
