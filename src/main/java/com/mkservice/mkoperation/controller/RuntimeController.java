package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.service.PublicationApprovalPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RuntimeController {
    private final Environment environment;private final UserRepository users;private final boolean simulation;
    private final PublicationApprovalPolicy approvalPolicy;
    private final com.mkservice.mkoperation.service.RecoveryMailSettings mail;
    public RuntimeController(Environment environment,UserRepository users,@Value("${mkoperation.simulation.enabled:false}")boolean simulation,PublicationApprovalPolicy approvalPolicy,com.mkservice.mkoperation.service.RecoveryMailSettings mail){this.environment=environment;this.users=users;this.simulation=simulation;this.approvalPolicy=approvalPolicy;this.mail=mail;}
    public record RuntimeInfo(boolean localDemo,boolean needsSetup,boolean simulationEnabled,boolean institutionalApprovalRequired,boolean passwordRecoveryEmailEnabled) { }
    @GetMapping("/api/runtime") public RuntimeInfo runtime(){boolean demo=environment.acceptsProfiles(Profiles.of("local-demo"));return new RuntimeInfo(demo,demo&&users.count()==0,simulation,approvalPolicy.institutionalRequired(),mail.enabled());}
}
