package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.dto.PublicationDtos.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.CurrentActor;
import com.mkservice.mkoperation.service.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest(properties={"mkoperation.simulation.enabled=true","mkoperation.scheduler.enabled=false","mkoperation.security.mfa-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class PublicationApprovalPolicyIntegrationTests {
    @Autowired PublicationWorkflow workflow;@Autowired PublicationExecutor executor;@Autowired PublicationStore store;
    @Autowired PublicationApprovalPolicy policy;@Autowired PublicationApprovalPolicyUpdate update;
    @Autowired UserRepository users;@Autowired CourseRepository courses;@Autowired UserCourseRepository links;
    @Autowired InstagramAccountRepository accounts;@Autowired PasswordEncoder encoder;@Autowired JdbcTemplate jdbc;
    @MockitoBean CurrentActor actor;
    @BeforeEach @AfterEach void clean(){
        jdbc.update("DELETE FROM publication_review_comments");jdbc.update("DELETE FROM publication_attempts");jdbc.update("DELETE FROM simulated_publication_receipts");
        jdbc.update("DELETE FROM publication_destinations");jdbc.update("DELETE FROM publication_media");jdbc.update("DELETE FROM publications");
    }
    @Test void defaultPolicyPublishesAllInstitutionalFormatsWithoutDirectionApproval()throws Exception{
        assertFalse(policy.institutionalRequired());
        User marketing=user(Role.MARKETING,true),direction=user(Role.MANAGEMENT,false),coordinator=user(Role.COORDINATION,false),editor=user(Role.MARKETING,false);
        var official=account(null,direction);
        for(String format:List.of("POST","STORY","CAROUSEL","REEL")){
            var p=create(marketing,format,null,List.of(official));
            assertEquals("NONE",p.destinations().get(0).requiredApprover());assertEquals("NOT_REQUIRED",p.destinations().get(0).approval());
            for(User denied:List.of(direction,coordinator,editor)){as(denied);assertEquals(403,assertThrows(ResponseStatusException.class,()->confirm(p)).getStatusCode().value());}
            as(marketing);for(UUID id:confirm(p))executor.execute(id);
            assertEquals("SIMULATED",workflow.get(p.id()).destinations().get(0).status());
        }
    }
    @Test void ownCourseAndInstitutionNeedMarketingReceptionButNoCoordinatorOrDirectionApproval()throws Exception{
        var coordinator=user(Role.COORDINATION,false);var source=course(coordinator);var marketing=user(Role.MARKETING,true);
        var own=account(source,marketing);var official=account(null,marketing);
        var p=create(coordinator,"POST",source,List.of(own,official));
        as(marketing);assertEquals(409,assertThrows(ResponseStatusException.class,()->confirm(p)).getStatusCode().value());
        as(coordinator);workflow.submit(p.id(),p.revision());
        as(marketing);assertEquals(409,assertThrows(ResponseStatusException.class,()->confirm(p)).getStatusCode().value());
        var received=workflow.submit(p.id(),p.revision());
        assertTrue(received.destinations().stream().allMatch(d->d.requiredApprover().equals("NONE")&&d.status().equals("READY")));
        for(UUID id:confirm(received))executor.execute(id);
        assertTrue(workflow.get(p.id()).destinations().stream().allMatch(d->d.status().equals("SIMULATED")));
    }
    @Test void eachOtherCourseApprovesOnlyItsDestinationAfterMarketingForwards()throws Exception{
        var a=user(Role.COORDINATION,false);var ca=course(a);var b=user(Role.COORDINATION,false);var cb=course(b);
        var c=user(Role.COORDINATION,false);var cc=course(c);var marketing=user(Role.MARKETING,true);var direction=user(Role.MANAGEMENT,false);
        var own=account(ca,marketing);var other=account(cb,marketing);var third=account(cc,marketing);
        var p=create(a,"POST",ca,List.of(own,other,third));
        assertEquals("NONE",destination(p,own).requiredApprover());assertEquals("COORDINATION",destination(p,other).requiredApprover());
        as(a);workflow.submit(p.id(),p.revision());as(b);
        UUID otherId=destination(p,other).id();long revision=p.revision();
        assertEquals(403,assertThrows(ResponseStatusException.class,()->workflow.decide(otherId,new DecisionRequest(revision,true,""))).getStatusCode().value());
        as(marketing);p=workflow.submit(p.id(),p.revision());
        for(User denied:List.of(a,c,direction)){as(denied);assertEquals(403,assertThrows(ResponseStatusException.class,()->workflow.decide(otherId,new DecisionRequest(revision,true,""))).getStatusCode().value());}
        as(b);workflow.decide(otherId,new DecisionRequest(revision,true,""));as(marketing);
        for(UUID id:confirm(p))executor.execute(id);
        var result=workflow.get(p.id());assertEquals("SIMULATED",destination(result,own).status());assertEquals("SIMULATED",destination(result,other).status());
        assertEquals("PENDING_APPROVAL",destination(result,third).status());
    }
    @Test void changedCrossCourseVersionStillInvalidatesApproval()throws Exception{
        var a=user(Role.COORDINATION,false);var source=course(a);var b=user(Role.COORDINATION,false);var target=account(course(b),a);var marketing=user(Role.MARKETING,true);
        var p=create(a,"POST",source,List.of(target));as(a);workflow.submit(p.id(),p.revision());as(marketing);workflow.submit(p.id(),p.revision());as(b);workflow.decide(destination(p,target).id(),new DecisionRequest(1L,true,""));
        as(marketing);var revised=workflow.save(p.id(),new SaveRequest(p.title(),p.format(),"Legenda alterada",source.getId(),1L,List.of(new TargetInput(target.getId(),null,false)),List.of("existing:"+p.media().get(0).id())),List.of());
        assertEquals("PENDING",revised.destinations().get(0).approval());assertEquals(409,assertThrows(ResponseStatusException.class,()->confirm(revised)).getStatusCode().value());
    }
    @Test void outstandingLegacyRequirementsAreUpdatedAuditedAndNeverDispatchAutomatically()throws Exception{
        var marketing=user(Role.MARKETING,true);var official=account(null,marketing);var p=create(marketing,"POST",null,List.of(official));
        var id=p.destinations().get(0).id();
        jdbc.update("UPDATE publication_destinations SET required_approver='MANAGEMENT',approval='APPROVED',approved_by=?,approved_revision=1,approval_reason='Revisão anterior',approved_at=CURRENT_TIMESTAMP,status='SCHEDULED',confirmed_by=?,confirmed_revision=1,scheduled_at=CURRENT_TIMESTAMP WHERE id=?",marketing.getId(),marketing.getId(),id);
        update.run(null);var changed=store.destination(id,false).orElseThrow();
        assertEquals("NONE",changed.requiredApprover());assertEquals("NOT_REQUIRED",changed.approval());assertEquals("SUSPENDED",changed.status());assertNull(changed.confirmedRevision());
        assertEquals("Revisão anterior",changed.approvalReason());assertEquals(marketing.getId(),changed.approvedBy());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action='APPROVAL_POLICY_UPDATED' AND resource_id=?",Integer.class,p.id()));
        update.run(null);assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action='APPROVAL_POLICY_UPDATED' AND resource_id=?",Integer.class,p.id()));
        executor.execute(id);assertTrue(store.existingReceipt(id).isEmpty());
        as(marketing);for(UUID pending:confirm(workflow.get(p.id())))executor.execute(pending);
        update.run(null);assertEquals("SIMULATED",store.destination(id,false).orElseThrow().status());assertTrue(store.existingReceipt(id).isPresent());
    }
    private void as(User user){when(actor.requireUser()).thenReturn(user);}
    private List<UUID> confirm(Detail p){return workflow.confirm(p.id(),new ConfirmRequest(p.revision(),"CONFIRMAR",null,false,false,Set.of(),Set.of()));}
    private User user(Role role,boolean publish){String name="policy"+UUID.randomUUID().toString().replace("-","");var u=new User(name,name,name+"@example.invalid",role,encoder.encode(UUID.randomUUID().toString()));if(publish)u.changePublishingPermissions(true,false);return users.saveAndFlush(u);}
    private Course course(User user){var course=courses.saveAndFlush(new Course("Curso "+UUID.randomUUID()));links.saveAndFlush(new UserCourse(user,course));return course;}
    private InstagramAccount account(Course course,User owner){if(course==null){var previous=accounts.findAll().stream().filter(a->a.getType()==InstagramAccountType.INSTITUTIONAL).findFirst();if(previous.isPresent())return previous.get();}return accounts.saveAndFlush(new InstagramAccount(course==null?InstagramAccountType.INSTITUTIONAL:InstagramAccountType.COURSE,course,"policy_"+UUID.randomUUID().toString().replace("-",""),"Perfil "+UUID.randomUUID(),owner));}
    private Detail create(User user,String format,Course source,List<InstagramAccount> targets)throws Exception{
        as(user);boolean reel=format.equals("REEL");byte[] data=reel?PublicationWorkflowIntegrationTests.reel():PublicationWorkflowIntegrationTests.png(1);
        var files=new ArrayList<org.springframework.web.multipart.MultipartFile>();files.add(new MockMultipartFile("files",reel?"clip.mp4":"photo.png",reel?"video/mp4":"image/png",data));
        if(format.equals("CAROUSEL"))files.add(new MockMultipartFile("files","second.png","image/png",PublicationWorkflowIntegrationTests.png(2)));
        return workflow.save(null,new SaveRequest("Teste "+UUID.randomUUID(),format,"Legenda "+UUID.randomUUID(),source==null?null:source.getId(),null,targets.stream().map(t->new TargetInput(t.getId(),null,false)).toList(),null),files);
    }
    private DestinationView destination(Detail p,InstagramAccount account){return p.destinations().stream().filter(d->d.accountId().equals(account.getId())).findFirst().orElseThrow();}
}
