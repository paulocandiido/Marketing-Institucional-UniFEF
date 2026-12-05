package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.service.PublicationExecutor;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"mkoperation.simulation.enabled=true","mkoperation.scheduler.enabled=false","mkoperation.approvals.institutional-required=true","mkoperation.security.mfa-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@ActiveProfiles("test")
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class PublicationWorkflowIntegrationTests {
    @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;@Autowired UserRepository users;
    @Autowired CourseRepository courses;@Autowired UserCourseRepository links;
    @Autowired InstagramAccountRepository accounts;@Autowired PasswordEncoder encoder;@Autowired PublicationExecutor executor;
    final JsonMapper json=JsonMapper.builder().build();static final AtomicInteger client=new AtomicInteger();
    record Person(User user,String password,MockHttpSession session) { }
    @BeforeEach @AfterEach void cleanOnlyWorkflowFixtures(){
        jdbc.update("DELETE FROM publication_review_comments");jdbc.update("DELETE FROM publication_attempts");jdbc.update("DELETE FROM simulated_publication_receipts");
        jdbc.update("DELETE FROM publication_destinations");jdbc.update("DELETE FROM publication_media");jdbc.update("DELETE FROM publications");
    }
    @Test void shellIsPublicButProtectedApisStayPrivate()throws Exception{
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html")); mvc.perform(get("/index.html")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("UniFEF Comunica")));
        mvc.perform(get("/assets/app.js")).andExpect(status().isOk());
        mvc.perform(get("/api/publications")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/local-setup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }
    @Test void notificationsStayWithinCourseScopeAndReadStateBelongsToThePerson()throws Exception{
        Person marketing=person(Role.MARKETING,true),a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false);
        course(a);Course courseB=course(b);var target=account(marketing.user(),false,courseB);
        var p=create(marketing,"POST",null,List.of(target(target,null,true)),png(1));
        assertEquals(0,inbox(b).path("items").size());p=submit(marketing,p);
        assertEquals(0,inbox(a).path("items").size());var list=inbox(b);assertEquals(1,list.path("items").size());
        String key=list.path("items").get(0).path("key").asText();
        mvc.perform(write(post("/api/notifications/{key}/read",key),a,Map.of())).andExpect(status().isNotFound());
        mvc.perform(post("/api/notifications/{key}/read",key).session(b.session())).andExpect(status().isForbidden());
        mvc.perform(write(post("/api/notifications/{key}/read",key),b,Map.of())).andExpect(status().isNoContent());assertEquals(0,inbox(b).path("items").size());
        decision(b,p,target,true,200);assertEquals(1,inbox(marketing).path("items").size());
        assertTrue(inbox(marketing).path("items").get(0).path("message").asText().contains("Aprovação recebida"));
    }
    @Test void marketingReceivesRequestsAndDirectionOnlyItsPendingApprovals()throws Exception{
        Person marketing=person(Role.MARKETING,true),coordinator=person(Role.COORDINATION,false),direction=person(Role.MANAGEMENT,false);
        Course source=course(coordinator);var own=account(direction.user(),false,source);var official=account(direction.user(),true,null);
        var p=create(coordinator,"POST",source.getId(),List.of(target(own,null,false),target(official,null,false)),png(1));
        p=submit(coordinator,p);assertEquals(2,inbox(marketing).path("items").size());assertEquals(0,inbox(direction).path("items").size());
        p=submit(marketing,p);assertEquals(1,inbox(direction).path("items").size());
        decision(direction,p,official,false,200);var notices=inbox(coordinator).path("items");
        assertTrue(notices.toString().contains("reprovado"));
        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
    }
    private JsonNode inbox(Person person)throws Exception{return tree(mvc.perform(get("/api/notifications").session(person.session())).andExpect(status().isOk()).andReturn());}
    @Test void reelUploadIsVerifiedAndSupportsPrivateByteRanges()throws Exception{
        Person marketing=person(Role.MARKETING,true),other=person(Role.COORDINATION,false);
        InstagramAccount target=account(marketing.user(),false,null);
        byte[] horizontal;try(var input=getClass().getResourceAsStream("/media/reel-horizontal.mp4")){horizontal=input.readAllBytes();}
        JsonNode p=create(marketing,"REEL",null,List.of(target(target,null,false)),horizontal);
        String url=p.path("media").get(0).path("url").asText();
        assertEquals("video/mp4",p.path("media").get(0).path("contentType").asText());
        mvc.perform(get(url).session(marketing.session()).header("Range","bytes=0-31"))
                .andExpect(status().isPartialContent()).andExpect(content().contentType("video/mp4"))
                .andExpect(header().string("Content-Security-Policy",org.hamcrest.Matchers.containsString("media-src 'self' blob:")))
                .andExpect(header().string("Content-Range",org.hamcrest.Matchers.startsWith("bytes 0-31/")))
                .andExpect(content().bytes(Arrays.copyOf(jdbc.queryForObject("SELECT data FROM publication_media WHERE id=?",byte[].class,UUID.fromString(p.path("media").get(0).path("id").asText())),32)));
        mvc.perform(get(url).session(marketing.session()).header("Range","bytes=999999999-" )).andExpect(status().isRequestedRangeNotSatisfiable());
        mvc.perform(get(url).session(other.session())).andExpect(status().isForbidden());
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        assertEquals("SIMULATED",dest(confirm(marketing,p,Map.of(),200),target).path("status").asText());
    }
    @Test void reelOfficialApprovalBindsExactVideoAndCannotBeSentByDirection()throws Exception{
        Person marketing=person(Role.MARKETING,true),direction=person(Role.MANAGEMENT,false);
        InstagramAccount official=account(direction.user(),true,null);
        JsonNode p=create(marketing,"REEL",null,List.of(target(official,null,false)),reel());
        confirm(marketing,p,Map.of(),409);
        p=decision(direction,submit(marketing,p),official,true,200);
        confirm(direction,p,Map.of(),403);
        var body=body("REEL",null,List.of(target(official,"Legenda alterada",false)));
        body.put("revision",1);body.put("mediaOrder",List.of("existing:"+p.path("media").get(0).path("id").asText()));
        p=save(marketing,p.path("id").asText(),body,List.of(),200);
        assertEquals("PENDING",dest(p,official).path("approval").asText());confirm(marketing,p,Map.of(),409);
        p=decision(direction,submit(marketing,p),official,true,200);
        assertEquals("SIMULATED",dest(confirm(marketing,p,Map.of(),200),official).path("status").asText());
    }
    @Test void withdrawingVideoPublisherPermissionBlocksTheScheduledReel()throws Exception{
        Person marketing=person(Role.MARKETING,true),direction=person(Role.MANAGEMENT,false);
        InstagramAccount target=account(direction.user(),false,null);
        JsonNode p=confirm(marketing,create(marketing,"REEL",null,List.of(target(target,null,false)),reel()),Map.of("scheduledAt",Instant.now().plusSeconds(60).toString()),200);
        permission(direction,marketing,false,false,200);makeDue(p);executor.execute(UUID.fromString(dest(p,target).path("id").asText()));
        assertEquals("SUSPENDED",dest(read(direction,p),target).path("status").asText());assertEquals(0,count("simulated_publication_receipts"));
    }
    @Test void videoCannotBeSmuggledIntoImageFormatsOrReusedAfterChangingFormat()throws Exception{
        Person marketing=person(Role.MARKETING,true);InstagramAccount target=account(marketing.user(),false,null);
        save(marketing,null,body("POST",null,List.of(target(target,null,false))),List.of(reel()),400);
        save(marketing,null,body("REEL",null,List.of(target(target,null,false))),List.of(png(1)),400);
        JsonNode p=create(marketing,"REEL",null,List.of(target(target,null,false)),reel());
        var body=body("STORY",null,List.of(target(target,null,false)));body.put("revision",1);
        body.put("mediaOrder",List.of("existing:"+p.path("media").get(0).path("id").asText()));
        save(marketing,p.path("id").asText(),body,List.of(),400);
        assertEquals("REEL",read(marketing,p).path("format").asText());
    }
    static byte[] reel()throws Exception{try(var input=PublicationWorkflowIntegrationTests.class.getResourceAsStream("/media/reel-valid.mp4")){return input.readAllBytes();}}
    @Test void marketingPublishesTheirCourseContentWithoutApprovalAndRepeatedConfirmationIsIdempotent()throws Exception{
        Person marketing=person(Role.MARKETING,true);InstagramAccount course=account(marketing.user(),false,null);
        JsonNode p=create(marketing,"POST",null,List.of(target(course,null,false)),png(1));
        assertEquals("NOT_REQUIRED",p.path("destinations").get(0).path("approval").asText());
        JsonNode sent=confirm(marketing,p,Map.of(),200);
        assertEquals("SIMULATED",dest(sent,course).path("status").asText());
        String receipt=dest(sent,course).path("simulationId").asText();
        JsonNode again=confirm(marketing,p,Map.of(),200);
        assertEquals(receipt,dest(again,course).path("simulationId").asText());assertEquals(1,count("simulated_publication_receipts"));
        assertEquals(1,jdbc.queryForObject("SELECT attempt_count FROM publication_destinations WHERE account_id=?",Integer.class,course.getId()));
    }
    @Test void officialAlwaysRequiresDirectionAndDirectionNeverExecutesTheSend()throws Exception{
        Person marketing=person(Role.MARKETING,true),management=person(Role.MANAGEMENT,false),coordinator=person(Role.COORDINATION,false);
        InstagramAccount official=account(management.user(),true,null);
        JsonNode p=create(marketing,"STORY",null,List.of(target(official,null,false)),png(1));
        confirm(marketing,p,Map.of(),409);p=submit(marketing,p);
        decision(coordinator,p,official,true,403);p=decision(management,p,official,true,200);
        confirm(management,p,Map.of(),403);JsonNode result=confirm(marketing,p,Map.of(),200);
        assertEquals("SIMULATED",dest(result,official).path("status").asText());
    }
    @Test void crossCourseApprovalBelongsOnlyToDestinationCoordinatorAndPublicationBelongsToMarketing()throws Exception{
        Person a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false),management=person(Role.MANAGEMENT,false),marketing=person(Role.MARKETING,true);
        Course origin=course(a),destination=course(b);InstagramAccount target=account(management.user(),false,destination);
        JsonNode p=submit(a,create(a,"POST",origin.getId(),List.of(target(target,null,false)),png(1)));
        assertEquals("REQUESTED",dest(p,target).path("status").asText());
        decision(b,p,target,true,403);p=submit(marketing,p);
        decision(a,p,target,true,403);decision(management,p,target,true,403);p=decision(b,p,target,true,200);
        confirm(a,p,Map.of(),403);assertEquals("SIMULATED",dest(confirm(marketing,p,Map.of(),200),target).path("status").asText());
    }
    @Test void changingContentInvalidatesApprovalAndCancelsThePreviouslyConfirmedVersion()throws Exception{
        Person m=person(Role.MARKETING,true),d=person(Role.MANAGEMENT,false);InstagramAccount official=account(d.user(),true,null);
        JsonNode p=decision(d,submit(m,create(m,"POST",null,List.of(target(official,null,false)),png(1))),official,true,200);
        p=confirm(m,p,Map.of("scheduledAt",Instant.now().plusSeconds(600).toString()),200);
        UUID oldDestination=UUID.fromString(dest(p,official).path("id").asText());
        Map<String,Object> body=body("POST",null,List.of(target(official,"Nova legenda",false)));
        body.put("revision",1);body.put("mediaOrder",List.of("existing:"+p.path("media").get(0).path("id").asText()));
        JsonNode revised=save(m,p.path("id").asText(),body,List.of(),200);
        assertEquals(2,revised.path("revision").asLong());assertEquals("PENDING",dest(revised,official).path("approval").asText());
        executor.execute(oldDestination);assertEquals(0,count("simulated_publication_receipts"));confirm(m,revised,Map.of(),409);
        Map<String,Object> obsolete=Map.of("revision",1,"approve",true,"reason","");
        mvc.perform(write(post("/api/publications/destinations/{id}/decision",dest(revised,official).path("id").asText()),d,obsolete)).andExpect(status().isConflict());
    }
    @Test void withdrawingOnlyPublishingPermissionKeepsLoginButBlocksScheduledExecutionEvenAfterRegrant()throws Exception{
        Person m=person(Role.MARKETING,true),d=person(Role.MANAGEMENT,false);InstagramAccount a=account(d.user(),false,null);
        JsonNode p=confirm(m,create(m,"POST",null,List.of(target(a,null,false)),png(1)),Map.of("scheduledAt",Instant.now().plusSeconds(60).toString()),200);
        permission(d,m,false,false,200);mvc.perform(get("/api/me").session(m.session())).andExpect(status().isOk()).andExpect(jsonPath("$.canPublish").value(false));
        permission(d,m,true,false,200);makeDue(p);executor.execute(UUID.fromString(dest(p,a).path("id").asText()));
        JsonNode blocked=read(d,p);assertEquals("SUSPENDED",dest(blocked,a).path("status").asText());assertEquals(0,count("simulated_publication_receipts"));
        assertEquals("SIMULATED",dest(confirm(m,blocked,Map.of(),200),a).path("status").asText());
    }
    @Test void revokingSystemAccessBlocksTheQueuedJobAndAllFurtherRequests()throws Exception{
        Person m=person(Role.MARKETING,true),d=person(Role.MANAGEMENT,false);InstagramAccount a=account(d.user(),false,null);
        JsonNode p=confirm(m,create(m,"POST",null,List.of(target(a,null,false)),png(1)),Map.of("scheduledAt",Instant.now().plusSeconds(60).toString()),200);
        mvc.perform(write(patch("/api/users/{id}/status",m.user().getId()),d,Map.of("active",false))).andExpect(status().isOk());
        makeDue(p);executor.execute(UUID.fromString(dest(p,a).path("id").asText()));
        assertEquals("SUSPENDED",dest(read(d,p),a).path("status").asText());assertEquals(0,count("simulated_publication_receipts"));
        mvc.perform(get("/api/publications").session(m.session())).andExpect(status().isUnauthorized());
    }
    @Test void suspensionBlocksOnlyOutstandingDestinations()throws Exception{
        Person m=person(Role.MARKETING,true),d=person(Role.MANAGEMENT,false);InstagramAccount a=account(d.user(),false,null);
        JsonNode p=confirm(m,create(m,"POST",null,List.of(target(a,null,false)),png(1)),Map.of("scheduledAt",Instant.now().plusSeconds(60).toString()),200);
        mvc.perform(write(post("/api/publications/{id}/suspend",p.path("id").asText()),d,Map.of())).andExpect(status().isOk());
        makeDue(p);executor.execute(UUID.fromString(dest(p,a).path("id").asText()));assertEquals(0,count("simulated_publication_receipts"));
    }
    @Test void partialFailuresRetryOnlyFailedTargetsAndUnknownResultsRequireReconciliation()throws Exception{
        Person m=person(Role.MARKETING,true);InstagramAccount a=account(m.user(),false,null),b=account(m.user(),false,null),c=account(m.user(),false,null);
        JsonNode p=create(m,"POST",null,List.of(target(a,null,false),target(b,null,false),target(c,null,false)),png(1));
        JsonNode mixed=confirm(m,p,Map.of("failAccounts",List.of(b.getId()),"unknownAccounts",List.of(c.getId())),200);
        assertEquals("SIMULATED",dest(mixed,a).path("status").asText());assertEquals("FAILED",dest(mixed,b).path("status").asText());assertEquals("UNKNOWN",dest(mixed,c).path("status").asText());
        String receipt=dest(mixed,a).path("simulationId").asText();JsonNode retried=confirm(m,mixed,Map.of("retryFailures",true),200);
        assertEquals(receipt,dest(retried,a).path("simulationId").asText());assertEquals("SIMULATED",dest(retried,b).path("status").asText());assertEquals("UNKNOWN",dest(retried,c).path("status").asText());
        assertEquals(3,count("simulated_publication_receipts"));confirm(m,retried,Map.of("retryFailures",true),409);
        mvc.perform(write(post("/api/publications/destinations/{id}/reconcile",dest(retried,c).path("id").asText()),m,Map.of()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.destinations[?(@.status == 'UNKNOWN')]").isEmpty());
        assertEquals(3,count("simulated_publication_receipts"));
    }
    @Test void duplicateContentRequiresExplicitAcknowledgementPerProfile()throws Exception{
        Person m=person(Role.MARKETING,true);InstagramAccount a=account(m.user(),false,null);
        confirm(m,create(m,"POST",null,List.of(target(a,null,false)),png(1)),Map.of(),200);
        JsonNode repeated=create(m,"POST",null,List.of(target(a,null,false)),png(1));assertTrue(dest(repeated,a).path("duplicate").asBoolean());
        confirm(m,repeated,Map.of(),409);confirm(m,repeated,Map.of("acknowledgeDuplicates",true),200);assertEquals(2,count("simulated_publication_receipts"));
    }
    @Test void captionOverridesAndVisibilityDoNotLeakOtherCourseDestinations()throws Exception{
        Person m=person(Role.MARKETING,true),a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false);
        InstagramAccount ta=account(m.user(),false,course(a)),tb=account(m.user(),false,course(b));
        JsonNode p=create(m,"POST",null,List.of(target(ta,null,true),target(tb,"Somente curso B",false)),png(1));
        assertEquals("Legenda principal",dest(p,ta).path("caption").asText());assertEquals("Somente curso B",dest(p,tb).path("caption").asText());
        mvc.perform(get("/api/publications/{id}",p.path("id").asText()).session(a.session())).andExpect(status().isForbidden());
        mvc.perform(get(p.path("media").get(0).path("url").asText()).session(a.session())).andExpect(status().isForbidden());
        p=submit(m,p);
        JsonNode own=read(a,p);assertEquals(1,own.path("destinations").size());assertFalse(own.toString().contains("Somente curso B"));
        Person stranger=person(Role.COORDINATION,false);mvc.perform(get("/api/publications/{id}",p.path("id").asText()).session(stranger.session())).andExpect(status().isForbidden());
        mvc.perform(get(p.path("media").get(0).path("url").asText()).session(stranger.session())).andExpect(status().isForbidden());
    }
    @Test void carouselOrderIsPreservedAndMediaRejectsDisguisedMarkup()throws Exception{
        Person m=person(Role.MARKETING,true);InstagramAccount a=account(m.user(),false,null);
        JsonNode p=create(m,"CAROUSEL",null,List.of(target(a,null,false)),png(1),png(2));
        String first=p.path("media").get(0).path("id").asText(),second=p.path("media").get(1).path("id").asText();
        Map<String,Object> body=body("CAROUSEL",null,List.of(target(a,null,false)));body.put("revision",1);body.put("mediaOrder",List.of("existing:"+second,"existing:"+first));
        JsonNode changed=save(m,p.path("id").asText(),body,List.of(),200);
        String digest=jdbc.queryForObject("SELECT digest FROM publication_media WHERE id=?",String.class,UUID.fromString(second));
        assertEquals(digest,jdbc.queryForObject("SELECT digest FROM publication_media WHERE id=?",String.class,UUID.fromString(changed.path("media").get(0).path("id").asText())));
        save(m,null,body("POST",null,List.of(target(a,null,false))),List.of("<svg><script>bad()</script></svg>".getBytes(StandardCharsets.UTF_8)),400);
    }
    @Test void schedulingWithPriorConfirmationExecutesWithoutAnOnlineUser()throws Exception{
        Person m=person(Role.MARKETING,true);InstagramAccount a=account(m.user(),false,null);
        JsonNode p=confirm(m,create(m,"POST",null,List.of(target(a,null,false)),png(1)),Map.of("scheduledAt",Instant.now().plusSeconds(60).toString()),200);
        mvc.perform(post("/api/auth/logout").session(m.session()).with(csrf())).andExpect(status().isNoContent());
        makeDue(p);executor.execute(UUID.fromString(dest(p,a).path("id").asText()));assertEquals(1,count("simulated_publication_receipts"));
    }
    @Test void losingSourceCourseRemovesCreatorAccessWithoutLeakingOldMedia()throws Exception{
        Person a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false),d=person(Role.MANAGEMENT,false);
        Course origin=course(a);InstagramAccount destination=account(d.user(),false,course(b));
        JsonNode p=create(a,"POST",origin.getId(),List.of(target(destination,null,false)),png(1));
        mvc.perform(write(put("/api/users/{id}/courses",a.user().getId()),d,Map.of("courseIds",List.of()))).andExpect(status().isOk());
        mvc.perform(get("/api/publications/{id}",p.path("id").asText()).session(a.session())).andExpect(status().isForbidden());
        mvc.perform(get(p.path("media").get(0).path("url").asText()).session(a.session())).andExpect(status().isForbidden());
    }
    @Test void onlyManagementCanGrantPublishingEvenForLegacyMarketingLeaders()throws Exception{
        Person management=person(Role.MANAGEMENT,false),lead=person(Role.MARKETING,false),member=person(Role.MARKETING,false);
        permission(management,lead,false,true,400);
        // Simulate a pre-existing flag with an already authenticated session.
        lead.user().changePublishingPermissions(false,true);users.saveAndFlush(lead.user());
        permission(lead,member,true,false,403);permission(lead,member,true,true,403);
        permission(lead,lead,true,false,403);
        mvc.perform(get("/api/marketing-members").session(lead.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/users").session(lead.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/me").session(lead.session())).andExpect(status().isOk()).andExpect(jsonPath("$.marketingLead").value(false));
        mvc.perform(write(patch("/api/users/{id}/publishing-permissions",member.user().getId()),management,Map.of("canPublish",true)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canPublish").value(true)).andExpect(jsonPath("$.marketingLead").value(false));
        permission(management,lead,true,false,200);
        assertFalse(users.findById(lead.user().getId()).orElseThrow().isMarketingLead());
        assertTrue(users.findById(lead.user().getId()).orElseThrow().canPublish());
    }
    @Test void missingConfirmationAndEditingAfterAnAttemptAreRejected()throws Exception{
        Person m=person(Role.MARKETING,true);InstagramAccount a=account(m.user(),false,null);JsonNode p=create(m,"POST",null,List.of(target(a,null,false)),png(1));
        confirm(m,p,Map.of("confirmation","NAO"),400);confirm(m,p,Map.of(),200);
        var body=body("POST",null,List.of(target(a,null,false)));body.put("revision",1);
        save(m,p.path("id").asText(),body,List.of(),409);
        assertEquals(1,count("simulated_publication_receipts"));
    }
    @Test void changingTheProfileUsernameBlocksItsOldScheduleAndRequiresFreshApproval()throws Exception{
        Person marketing=person(Role.MARKETING,true),management=person(Role.MANAGEMENT,false);
        InstagramAccount official=account(management.user(),true,null);
        JsonNode original=decision(management,submit(marketing,create(marketing,"POST",null,List.of(target(official,null,false)),png(1))),official,true,200);
        JsonNode scheduled=confirm(marketing,original,Map.of("scheduledAt",Instant.now().plusSeconds(60).toString()),200);
        String reviewedUsername=dest(scheduled,official).path("username").asText();
        String newUsername="changed_"+UUID.randomUUID().toString().replace("-","");
        renameProfile(management,official,newUsername,"Nome de exibição atualizado");
        assertEquals(reviewedUsername,dest(read(management,scheduled),official).path("username").asText(),"A aprovação deve continuar identificando o perfil revisado");
        makeDue(scheduled);executor.execute(UUID.fromString(dest(scheduled,official).path("id").asText()));
        JsonNode blocked=read(management,scheduled);
        assertEquals("SUSPENDED",dest(blocked,official).path("status").asText());assertEquals(0,count("simulated_publication_receipts"));
        confirm(marketing,blocked,Map.of(),409);
        Map<String,Object> revision=body("POST",null,List.of(target(official,null,false)));
        revision.put("revision",scheduled.path("revision").asLong());
        revision.put("mediaOrder",List.of("existing:"+scheduled.path("media").get(0).path("id").asText()));
        JsonNode revised=save(marketing,scheduled.path("id").asText(),revision,List.of(),200);
        assertEquals(newUsername,dest(revised,official).path("username").asText());
        assertEquals("PENDING",dest(revised,official).path("approval").asText());confirm(marketing,revised,Map.of(),409);
        revised=decision(management,submit(marketing,revised),official,true,200);
        assertEquals("SIMULATED",dest(confirm(marketing,revised,Map.of(),200),official).path("status").asText());
    }
    @Test void changingOnlyTheDisplayNameDoesNotInvalidateTheReviewedProfileIdentity()throws Exception{
        Person marketing=person(Role.MARKETING,true),management=person(Role.MANAGEMENT,false);
        InstagramAccount official=account(management.user(),true,null);
        JsonNode p=decision(management,submit(marketing,create(marketing,"POST",null,List.of(target(official,null,false)),png(1))),official,true,200);
        p=confirm(marketing,p,Map.of("scheduledAt",Instant.now().plusSeconds(60).toString()),200);
        renameProfile(management,official,dest(p,official).path("username").asText(),"Somente o nome foi atualizado");
        makeDue(p);executor.execute(UUID.fromString(dest(p,official).path("id").asText()));
        assertEquals("SIMULATED",dest(read(management,p),official).path("status").asText());
    }
    @Test void aNewCampaignCannotIgnoreAnUnknownResultEvenWithDuplicateAcknowledgement()throws Exception{
        Person marketing=person(Role.MARKETING,true);InstagramAccount account=account(marketing.user(),false,null);
        JsonNode unknown=confirm(marketing,create(marketing,"POST",null,List.of(target(account,null,false)),png(1)),
                Map.of("unknownAccounts",List.of(account.getId())),200);
        JsonNode repeated=create(marketing,"POST",null,List.of(target(account,null,false)),png(1));
        confirm(marketing,repeated,Map.of("acknowledgeDuplicates",true),409);assertEquals(1,count("simulated_publication_receipts"));
        mvc.perform(write(post("/api/publications/destinations/{id}/reconcile",dest(unknown,account).path("id").asText()),marketing,Map.of())).andExpect(status().isOk());
        confirm(marketing,repeated,Map.of(),409);
        assertEquals("SIMULATED",dest(confirm(marketing,repeated,Map.of("acknowledgeDuplicates",true),200),account).path("status").asText());
        assertEquals(2,count("simulated_publication_receipts"));
    }
    @Test void theWorkerRechecksUnknownResultsCreatedAfterTwoCampaignsWereScheduled()throws Exception{
        Person marketing=person(Role.MARKETING,true);InstagramAccount account=account(marketing.user(),false,null);
        String future=Instant.now().plusSeconds(60).toString();
        JsonNode first=confirm(marketing,create(marketing,"POST",null,List.of(target(account,null,false)),png(1)),
                Map.of("scheduledAt",future,"unknownAccounts",List.of(account.getId())),200);
        JsonNode second=confirm(marketing,create(marketing,"POST",null,List.of(target(account,null,false)),png(1)),
                Map.of("scheduledAt",future,"acknowledgeDuplicates",true),200);
        makeDue(first);makeDue(second);
        executor.execute(UUID.fromString(dest(first,account).path("id").asText()));
        executor.execute(UUID.fromString(dest(second,account).path("id").asText()));
        assertEquals("UNKNOWN",dest(read(marketing,first),account).path("status").asText());
        assertEquals("SUSPENDED",dest(read(marketing,second),account).path("status").asText());
        assertEquals(1,count("simulated_publication_receipts"));
    }
    @Test void registeringTheSameHistoricalUsernameUnderAnotherAccountCannotBypassReconciliation()throws Exception{
        Person marketing=person(Role.MARKETING,true),management=person(Role.MANAGEMENT,false);
        InstagramAccount oldAccount=account(management.user(),false,null);
        JsonNode unknown=confirm(marketing,create(marketing,"POST",null,List.of(target(oldAccount,null,false)),png(1)),
                Map.of("unknownAccounts",List.of(oldAccount.getId())),200);
        String originalUsername=dest(unknown,oldAccount).path("username").asText();
        renameProfile(management,oldAccount,"changed_"+UUID.randomUUID().toString().replace("-",""),"Perfil renomeado");
        Course anotherCourse=courses.saveAndFlush(new Course("Outro curso "+UUID.randomUUID()));
        JsonNode created=tree(mvc.perform(write(post("/api/instagram-accounts"),management,
                Map.of("type","COURSE","courseId",anotherCourse.getId(),"username",originalUsername,"displayName","Mesmo handle em outro registro")))
                .andExpect(status().isCreated()).andReturn());
        InstagramAccount replacement=accounts.findById(UUID.fromString(created.path("id").asText())).orElseThrow();
        JsonNode repeated=create(marketing,"POST",null,List.of(target(replacement,null,false)),png(1));
        confirm(marketing,repeated,Map.of("acknowledgeDuplicates",true),409);
        assertEquals(1,count("simulated_publication_receipts"));
        assertEquals(originalUsername,dest(read(marketing,unknown),oldAccount).path("username").asText());
    }
    @Test void successfulHistoryAlsoFollowsTheUsernameAcrossRegistryRecords()throws Exception{
        Person marketing=person(Role.MARKETING,true),management=person(Role.MANAGEMENT,false);
        InstagramAccount oldAccount=account(management.user(),false,null);
        JsonNode original=confirm(marketing,create(marketing,"POST",null,List.of(target(oldAccount,null,false)),png(1)),Map.of(),200);
        String originalUsername=dest(original,oldAccount).path("username").asText();
        renameProfile(management,oldAccount,"changed_"+UUID.randomUUID().toString().replace("-",""),"Perfil renomeado");
        Course anotherCourse=courses.saveAndFlush(new Course("Outro curso "+UUID.randomUUID()));
        InstagramAccount replacement=accounts.saveAndFlush(new InstagramAccount(InstagramAccountType.COURSE,anotherCourse,originalUsername,"Registro substituto",management.user()));
        JsonNode repeated=create(marketing,"POST",null,List.of(target(replacement,null,false)),png(1));
        assertTrue(dest(repeated,replacement).path("duplicate").asBoolean());confirm(marketing,repeated,Map.of(),409);
        assertEquals(1,count("simulated_publication_receipts"));
    }
    @Test void identityMigrationSuspendsLegacyWorkWithoutChangingSuccessesUnknownResultsOrReceipts()throws Exception{
        String schema="profile_upgrade_"+UUID.randomUUID().toString().replace("-","");
        try(var connection=Objects.requireNonNull(jdbc.getDataSource()).getConnection()){
            try(var statement=connection.createStatement()){statement.execute("CREATE SCHEMA "+schema);}
            try{
                connection.setSchema(schema);
                applyMigration(connection,"V1__create_access_foundation.sql");
                applyMigration(connection,"V2__create_instagram_account_registry.sql");
                applyMigration(connection,"V3__create_publication_workflow.sql");
                UUID userId=UUID.randomUUID(),accountId=UUID.randomUUID();
                try(var statement=connection.prepareStatement("INSERT INTO app_users(id,name,username,email,password_hash,role,active,created_at,version) VALUES(?,'Pessoa de teste','upgrade.user','upgrade@example.invalid','synthetic-test-hash','MARKETING',true,CURRENT_TIMESTAMP,0)")){statement.setObject(1,userId);statement.executeUpdate();}
                try(var statement=connection.prepareStatement("INSERT INTO instagram_accounts(id,account_type,username,display_name,active,registered_by,created_at,version) VALUES(?,'INSTITUTIONAL','snapshot_upgrade','Perfil de teste',true,?,CURRENT_TIMESTAMP,0)")){statement.setObject(1,accountId);statement.setObject(2,userId);statement.executeUpdate();}
                Map<String,UUID> destinationIds=new HashMap<>(),receipts=new HashMap<>();
                for(String state:List.of("SIMULATED","UNKNOWN","SCHEDULED")){
                    UUID publicationId=UUID.randomUUID(),destinationId=UUID.randomUUID();destinationIds.put(state,destinationId);
                    try(var statement=connection.prepareStatement("INSERT INTO publications(id,title,format,caption,creator_id,origin_role,content_revision,created_at) VALUES(?,'Teste','POST','Legenda',?,'MARKETING',1,CURRENT_TIMESTAMP)")){statement.setObject(1,publicationId);statement.setObject(2,userId);statement.executeUpdate();}
                    try(var statement=connection.prepareStatement("INSERT INTO publication_destinations(id,publication_id,account_id,content_revision,caption,fingerprint,required_approver,approval,approved_revision,approved_by,approved_at,status,confirmed_revision) VALUES(?,?,?,1,'Legenda','digest','MANAGEMENT','APPROVED',1,?,CURRENT_TIMESTAMP,?,1)")){statement.setObject(1,destinationId);statement.setObject(2,publicationId);statement.setObject(3,accountId);statement.setObject(4,userId);statement.setString(5,state);statement.executeUpdate();}
                    if(!state.equals("SCHEDULED")){UUID receipt=UUID.randomUUID();receipts.put(state,receipt);try(var statement=connection.prepareStatement("INSERT INTO simulated_publication_receipts(destination_id,simulation_id,created_at) VALUES(?,?,CURRENT_TIMESTAMP)")){statement.setObject(1,destinationId);statement.setObject(2,receipt);statement.executeUpdate();}}
                }
                applyMigration(connection,"V4__bind_destination_profile_identity.sql");
                try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT id,status,account_username,approval,approved_revision,approved_by,confirmed_revision FROM publication_destinations")){
                    int found=0;while(rows.next()){
                        found++;UUID id=rows.getObject("id",UUID.class);assertEquals("snapshot_upgrade",rows.getString("account_username"));
                        if(id.equals(destinationIds.get("SCHEDULED"))){assertEquals("SUSPENDED",rows.getString("status"));assertEquals("PENDING",rows.getString("approval"));assertNull(rows.getObject("approved_revision"));assertNull(rows.getObject("approved_by"));assertNull(rows.getObject("confirmed_revision"));}
                        else{assertTrue(Set.of("SIMULATED","UNKNOWN").contains(rows.getString("status")));assertEquals("APPROVED",rows.getString("approval"));assertEquals(1L,rows.getLong("confirmed_revision"));}
                    }assertEquals(3,found);
                }
                try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT destination_id,simulation_id FROM simulated_publication_receipts")){int found=0;while(rows.next()){found++;UUID id=rows.getObject("destination_id",UUID.class);String state=id.equals(destinationIds.get("SIMULATED"))?"SIMULATED":"UNKNOWN";assertEquals(receipts.get(state),rows.getObject("simulation_id",UUID.class));}assertEquals(2,found);}
            }finally{connection.setSchema("access_test");try(var statement=connection.createStatement()){statement.execute("DROP SCHEMA "+schema+" CASCADE");}}
        }
    }
    @Test void publishedHistoryShowsOnlySuccessfulOwnCourseDestinationsEvenForTheirCreator()throws Exception{
        Person marketing=person(Role.MARKETING,true),a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false);
        Course origin=course(a);InstagramAccount own=account(marketing.user(),false,origin),other=account(marketing.user(),false,course(b));
        JsonNode p=submit(a,create(a,"POST",origin.getId(),List.of(target(own,"Legenda do meu curso",false),target(other,"Legenda privada do outro curso",false)),png(1)));
        p=submit(marketing,p);assertEquals("NOT_REQUIRED",dest(p,own).path("approval").asText());p=decision(b,p,other,true,200);
        p=confirm(marketing,p,Map.of(),200);

        JsonNode history=published(a,0,20);assertEquals(1,history.path("content").size());
        JsonNode visible=history.path("content").get(0);assertEquals(1,visible.path("destinations").size());
        assertEquals(a.user().getName(),visible.path("creatorName").asText());
        assertEquals(marketing.user().getName(),visible.path("destinations").get(0).path("publisherName").asText());
        assertNotEquals(visible.path("creatorName").asText(),visible.path("destinations").get(0).path("publisherName").asText());
        assertTrue(visible.path("destinations").get(0).path("completedAt").isTextual());
        assertEquals(own.getId().toString(),visible.path("destinations").get(0).path("accountId").asText());
        assertFalse(visible.toString().contains("Legenda privada do outro curso"));
        for(String action:List.of("canEdit","canSubmit","canPublish","canSuspend")){assertFalse(visible.path(action).asBoolean());}
        assertFalse(visible.path("destinations").get(0).path("canApprove").asBoolean());
        mvc.perform(get("/api/publications/published/{id}",p.path("id").asText()).session(a.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.destinations.length()").value(1));
        mvc.perform(get(p.path("media").get(0).path("url").asText()).session(a.session())).andExpect(status().isOk());
    }
    @Test void publishedHistoryFiltersSuccessAndCourseBeforePaginationAndRejectsInconsistentReceipts()throws Exception{
        Person marketing=person(Role.MARKETING,true),coordinator=person(Role.COORDINATION,false);
        InstagramAccount own=account(marketing.user(),false,course(coordinator)),foreign=account(marketing.user(),false,null);
        JsonNode first=confirm(marketing,distinct(marketing,own),Map.of(),200);
        JsonNode second=confirm(marketing,distinct(marketing,own),Map.of(),200);
        confirm(marketing,distinct(marketing,foreign),Map.of(),200);
        JsonNode draft=distinct(marketing,own);
        confirm(marketing,distinct(marketing,own),Map.of("failAccounts",List.of(own.getId())),200);
        confirm(marketing,distinct(marketing,own),Map.of("unknownAccounts",List.of(own.getId())),200);
        confirm(marketing,distinct(marketing,own),Map.of("scheduledAt",Instant.now().plusSeconds(600).toString()),200);
        JsonNode inconsistent=confirm(marketing,distinct(marketing,own),Map.of(),200);
        jdbc.update("UPDATE publication_destinations SET simulation_id=? WHERE id=?",UUID.randomUUID(),UUID.fromString(dest(inconsistent,own).path("id").asText()));
        assertTrue(dest(read(marketing,inconsistent),own).path("publisherName").isNull());

        JsonNode page=published(coordinator,0,1);assertEquals(1,page.path("content").size());assertTrue(page.path("hasNext").asBoolean());
        assertEquals(second.path("id").asText(),page.path("content").get(0).path("id").asText());
        JsonNode next=published(coordinator,1,1);assertEquals(1,next.path("content").size());assertFalse(next.path("hasNext").asBoolean());
        assertEquals(first.path("id").asText(),next.path("content").get(0).path("id").asText());
        for(JsonNode unavailable:List.of(draft,inconsistent)){
            mvc.perform(get("/api/publications/published/{id}",unavailable.path("id").asText()).session(coordinator.session())).andExpect(status().isForbidden());
        }
    }
    @Test void partialSuccessHistoryDoesNotTreatFailureInOwnCourseAsPublication()throws Exception{
        Person marketing=person(Role.MARKETING,true),a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false);
        InstagramAccount own=account(marketing.user(),false,course(a)),other=account(marketing.user(),false,course(b));
        JsonNode p=confirm(marketing,create(marketing,"POST",null,List.of(target(own,null,false),target(other,"Outro destino",false)),png(1)),Map.of("failAccounts",List.of(other.getId())),200);
        assertEquals(1,published(a,0,20).path("content").size());assertEquals(0,published(b,0,20).path("content").size());
        mvc.perform(get("/api/publications/published/{id}",p.path("id").asText()).session(b.session())).andExpect(status().isForbidden());
        Person retryPublisher=person(Role.MARKETING,true);
        confirm(retryPublisher,p,Map.of("retryFailures",true),200);
        JsonNode ownHistory=published(a,0,20).path("content").get(0);
        JsonNode otherHistory=published(b,0,20).path("content").get(0);
        assertEquals(marketing.user().getName(),ownHistory.path("destinations").get(0).path("publisherName").asText());
        assertEquals(retryPublisher.user().getName(),otherHistory.path("destinations").get(0).path("publisherName").asText());
        assertFalse(ownHistory.toString().contains(retryPublisher.user().getName()));
    }
    @Test void historyAndMediaBecomeUnavailableImmediatelyWhenTheCourseLinkIsRemoved()throws Exception{
        Person marketing=person(Role.MARKETING,true),management=person(Role.MANAGEMENT,false),coordinator=person(Role.COORDINATION,false);
        InstagramAccount own=account(marketing.user(),false,course(coordinator));
        JsonNode p=confirm(marketing,distinct(marketing,own),Map.of(),200);
        assertEquals(1,published(coordinator,0,20).path("content").size());
        mvc.perform(write(put("/api/users/{id}/courses",coordinator.user().getId()),management,Map.of("courseIds",List.of()))).andExpect(status().isOk());
        assertEquals(0,published(coordinator,0,20).path("content").size());
        mvc.perform(get("/api/publications/published/{id}",p.path("id").asText()).session(coordinator.session())).andExpect(status().isForbidden());
        mvc.perform(get(p.path("media").get(0).path("url").asText()).session(coordinator.session())).andExpect(status().isForbidden());
    }
    @Test void courseHistoryEndpointsAreRestrictedToCoordination()throws Exception{
        mvc.perform(get("/api/publications/published")).andExpect(status().isUnauthorized());
        for(Role role:List.of(Role.MARKETING,Role.MANAGEMENT)){
            Person person=person(role,false);
            mvc.perform(get("/api/publications/published").session(person.session())).andExpect(status().isForbidden());
            mvc.perform(get("/api/publications/published/{id}",UUID.randomUUID()).session(person.session())).andExpect(status().isForbidden());
            mvc.perform(get("/api/publications?view=requests").session(person.session())).andExpect(status().isForbidden());
        }
    }
    @Test void coordinationRequestsStaySeparateFromApprovalsAndRequireMarketingForwarding()throws Exception{
        Person marketing=person(Role.MARKETING,true),a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false);
        Course origin=course(a);InstagramAccount own=account(marketing.user(),false,origin),other=account(marketing.user(),false,course(b));
        JsonNode request=create(a,"POST",origin.getId(),List.of(target(own,null,false),target(other,null,false)),png(1));
        String mediaUrl=request.path("media").get(0).path("url").asText();
        mvc.perform(get(mediaUrl).session(a.session())).andExpect(status().isOk());
        mvc.perform(get(mediaUrl).session(b.session())).andExpect(status().isForbidden());
        request=submit(a,request);assertEquals("REQUESTED",dest(request,own).path("status").asText());assertFalse(dest(request,own).path("canApprove").asBoolean());
        decision(a,request,own,true,403);decision(b,request,other,true,403);
        mvc.perform(get(mediaUrl).session(b.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/publications?view=approvals").session(b.session())).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        JsonNode incoming=submit(marketing,create(marketing,"POST",null,List.of(target(own,null,true)),png(2)));
        mvc.perform(get("/api/publications?view=requests&size=1").session(a.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.content[0].id").value(request.path("id").asText())).andExpect(jsonPath("$.hasNext").value(false));
        request=submit(marketing,request);
        assertEquals(marketing.user().getId(),jdbc.queryForObject("SELECT approval_requested_by FROM publication_destinations WHERE id=?",UUID.class,UUID.fromString(dest(request,own).path("id").asText())));
        mvc.perform(get("/api/publications?view=approvals").session(b.session())).andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(get(mediaUrl).session(b.session())).andExpect(status().isOk());
        decision(a,request,other,true,403);request=decision(b,request,other,true,200);assertEquals("NOT_REQUIRED",dest(read(a,request),own).path("approval").asText());
        confirm(a,request,Map.of(),403);
        assertEquals("SIMULATED",dest(confirm(marketing,request,Map.of(),200),own).path("status").asText());
        assertEquals("PENDING_APPROVAL",dest(read(a,incoming),own).path("status").asText());
    }
    JsonNode published(Person person,int page,int size)throws Exception{return tree(mvc.perform(get("/api/publications/published").param("page",String.valueOf(page)).param("size",String.valueOf(size)).session(person.session())).andExpect(status().isOk()).andReturn());}
    JsonNode distinct(Person marketing,InstagramAccount account)throws Exception{var data=body("POST",null,List.of(target(account,null,false)));data.put("caption","Legenda "+UUID.randomUUID());return save(marketing,null,data,List.of(png(1)),201);}
    void applyMigration(java.sql.Connection connection,String name)throws Exception{
        try(var input=getClass().getResourceAsStream("/db/migration/"+name)){assertNotNull(input);try(var statement=connection.createStatement()){statement.execute(new String(input.readAllBytes(),StandardCharsets.UTF_8));}}
    }
    void renameProfile(Person actor,InstagramAccount account,String username,String displayName)throws Exception{
        long version=accounts.findById(account.getId()).orElseThrow().getVersion();
        mvc.perform(write(put("/api/instagram-accounts/{id}",account.getId()),actor,
                Map.of("username",username,"displayName",displayName,"version",version))).andExpect(status().isOk());
    }
    Person person(Role role,boolean publish)throws Exception{String suffix=UUID.randomUUID().toString().replace("-","");String password=UUID.randomUUID().toString();User user=new User("Pessoa "+suffix,"p_"+suffix,suffix+"@example.invalid",role,encoder.encode(password));if(publish)user.changePublishingPermissions(true,false);user=users.saveAndFlush(user);int sequence=client.incrementAndGet();MvcResult login=mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr("203.0."+sequence/250+"."+(sequence%250+1));return r;}).param("username",user.getUsername()).param("password",password)).andExpect(status().isNoContent()).andReturn();return new Person(user,password,(MockHttpSession)login.getRequest().getSession(false));}
    Course course(Person coordinator){Course course=courses.saveAndFlush(new Course("Curso "+UUID.randomUUID()));links.saveAndFlush(new UserCourse(coordinator.user(),course));return course;}
    InstagramAccount account(User owner,boolean official,Course course){if(official){var existing=accounts.findAll().stream().filter(a->a.getType()==InstagramAccountType.INSTITUTIONAL).findFirst();if(existing.isPresent())return existing.get();}if(!official&&course==null)course=courses.saveAndFlush(new Course("Curso "+UUID.randomUUID()));return accounts.saveAndFlush(new InstagramAccount(official?InstagramAccountType.INSTITUTIONAL:InstagramAccountType.COURSE,course,"demo_"+UUID.randomUUID().toString().replace("-",""),"Perfil "+UUID.randomUUID(),owner));}
    Map<String,Object> target(InstagramAccount a,String caption,boolean approval){var map=new HashMap<String,Object>();map.put("accountId",a.getId());map.put("caption",caption);map.put("requestApproval",approval);return map;}
    Map<String,Object> body(String format,UUID source,List<Map<String,Object>> targets){var map=new HashMap<String,Object>();map.put("title","Conteúdo "+UUID.randomUUID());map.put("format",format);map.put("caption","Legenda principal");map.put("sourceCourseId",source);map.put("destinations",targets);return map;}
    JsonNode create(Person p,String format,UUID source,List<Map<String,Object>> targets,byte[]...media)throws Exception{return save(p,null,body(format,source,targets),Arrays.asList(media),201);}
    JsonNode save(Person p,String id,Map<String,Object> data,List<byte[]> media,int expected)throws Exception{var request=multipart("/api/publications"+(id==null?"":"/"+id));request.file(new MockMultipartFile("data","data.json","application/json",json.writeValueAsBytes(data)));for(byte[] image:media)request.file(new MockMultipartFile("files","test.png","image/png",image));if(id!=null)request.with(r->{r.setMethod("PUT");return r;});MvcResult result=mvc.perform(request.session(p.session()).with(csrf())).andExpect(status().is(expected)).andReturn();return expected<300?json.readTree(result.getResponse().getContentAsString()):null;}
    JsonNode submit(Person person,JsonNode p)throws Exception{return tree(mvc.perform(write(post("/api/publications/{id}/submit",p.path("id").asText()),person,Map.of("revision",p.path("revision").asLong()))).andExpect(status().isOk()).andReturn());}
    JsonNode decision(Person user,JsonNode p,InstagramAccount account,boolean approve,int expected)throws Exception{MvcResult result=mvc.perform(write(post("/api/publications/destinations/{id}/decision",dest(p,account).path("id").asText()),user,Map.of("revision",p.path("revision").asLong(),"approve",approve,"reason","Revisão de teste"))).andExpect(status().is(expected)).andReturn();return expected<300?tree(result):null;}
    JsonNode confirm(Person user,JsonNode p,Map<String,Object> extra,int expected)throws Exception{var request=new HashMap<String,Object>();request.put("revision",p.path("revision").asLong());request.put("confirmation","CONFIRMAR");request.put("retryFailures",false);request.put("acknowledgeDuplicates",false);request.put("failAccounts",List.of());request.put("unknownAccounts",List.of());request.putAll(extra);MvcResult result=mvc.perform(write(post("/api/publications/{id}/confirm",p.path("id").asText()),user,request)).andExpect(status().is(expected)).andReturn();return expected<300?tree(result):null;}
    void permission(Person actor,Person target,boolean publish,boolean lead,int expected)throws Exception{mvc.perform(write(patch("/api/users/{id}/publishing-permissions",target.user().getId()),actor,Map.of("canPublish",publish,"marketingLead",lead))).andExpect(status().is(expected));}
    JsonNode read(Person person,JsonNode p)throws Exception{return tree(mvc.perform(get("/api/publications/{id}",p.path("id").asText()).session(person.session())).andExpect(status().isOk()).andReturn());}
    JsonNode dest(JsonNode p,InstagramAccount account){for(JsonNode d:p.path("destinations"))if(d.path("accountId").asText().equals(account.getId().toString()))return d;throw new AssertionError("Destino esperado ausente");}
    JsonNode tree(MvcResult result)throws Exception{return json.readTree(result.getResponse().getContentAsString());}
    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request,Person p,Object body){return request.session(p.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));}
    void makeDue(JsonNode p){jdbc.update("UPDATE publication_destinations SET scheduled_at=CURRENT_TIMESTAMP-INTERVAL '1 second' WHERE publication_id=?",UUID.fromString(p.path("id").asText()));}
    int count(String table){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class);}
    static byte[] png(int color)throws Exception{var image=new BufferedImage(12,16,BufferedImage.TYPE_INT_RGB);for(int x=0;x<12;x++)for(int y=0;y<16;y++)image.setRGB(x,y,color==1?0x255A9D:0x4D987B);var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();}

    @Autowired com.mkservice.mkoperation.service.AccountSecurityService accountSecurity;
    @Test void workspaceSearchTraversesPagesAndReportsOnlyReceipts()throws Exception{
        Person m=person(Role.MARKETING,true);var target=account(m.user(),false,null);
        var original=create(m,"POST",null,List.of(target(target,null,false)),png(1));
        for(int i=0;i<104;i++)create(m,"POST",null,List.of(target(target,null,false)),png(2));
        mvc.perform(get("/api/workspace/publications").session(m.session()).param("q",original.path("title").asText()).param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(original.path("id").asText()));
        mvc.perform(get("/api/workspace/publications?view=report").session(m.session())).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        confirm(m,original,Map.of(),200);
        mvc.perform(get("/api/workspace/publications?view=report").session(m.session())).andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.content[0].destinations[0].publisherName").value(m.user().getName()));
        mvc.perform(get("/api/workspace/publications?from=2026-10-31&to=2026-10-01").session(m.session())).andExpect(status().isBadRequest());
    }
    @Test void duplicateDoesNotCopyApprovalOrConfirmationAndLibraryIsScoped()throws Exception{
        Person m=person(Role.MARKETING,true),a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false);Course ca=course(a);Course cb=course(b);var target=account(m.user(),false,ca);
        var p=submit(m,create(m,"POST",null,List.of(target(target,null,true)),png(1)));p=decision(a,p,target,true,200);p=confirm(m,p,Map.of(),200);
        var copy=tree(mvc.perform(write(post("/api/workspace/publications/{id}/duplicate",p.path("id").asText()),m,Map.of("revision",p.path("revision").asLong()))).andExpect(status().isOk()).andReturn());
        assertNotEquals(p.path("id").asText(),copy.path("id").asText());assertEquals("DRAFT",dest(copy,target).path("status").asText());assertEquals("PENDING",dest(copy,target).path("approval").asText());assertEquals(1,copy.path("media").size());
        mvc.perform(get("/api/workspace/media").session(b.session())).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        var body=body("POST",b.user().getId(),List.of(target(target,null,false)));body.put("sourceCourseId",cb.getId());body.put("mediaOrder",List.of("library:"+p.path("media").get(0).path("id").asText()));
        save(b,null,body,List.of(),403);
    }
    @Test void commentsRequireVisibleDestinationVersionAndCsrf()throws Exception{
        Person m=person(Role.MARKETING,true),a=person(Role.COORDINATION,false),b=person(Role.COORDINATION,false);Course ca=course(a);Course cb=course(b);var target=account(m.user(),false,ca);
        var p=submit(m,create(m,"POST",null,List.of(target(target,null,true)),png(1)));String id=dest(p,target).path("id").asText();
        mvc.perform(write(post("/api/workspace/destinations/{id}/comments",id),a,Map.of("revision",p.path("revision").asLong(),"message","Ajustar a data da legenda"))).andExpect(status().isNoContent());
        mvc.perform(get("/api/workspace/destinations/{id}/comments",id).session(a.session())).andExpect(status().isOk()).andExpect(jsonPath("$[0].author").value(a.user().getName()));
        mvc.perform(get("/api/workspace/destinations/{id}/comments",id).session(b.session())).andExpect(status().isForbidden());
        mvc.perform(write(post("/api/workspace/destinations/{id}/comments",id),m,Map.of("revision",99,"message","Versão antiga"))).andExpect(status().isConflict());
        assertEquals("PENDING",dest(read(m,p),target).path("approval").asText());
        mvc.perform(post("/api/workspace/destinations/{id}/comments",id).session(a.session()).contentType(MediaType.APPLICATION_JSON).content("{}" )).andExpect(status().isForbidden());
    }
    @Test void mfaEnrollmentRequiresPasswordAndLoginConsumesRecoveryCodeOnce()throws Exception{
        Person m=person(Role.MARKETING,false);
        mvc.perform(write(post("/api/me/security/enrollment"),m,Map.of("currentPassword","wrong"))).andExpect(status().isForbidden());
        var enrollment=tree(mvc.perform(write(post("/api/me/security/enrollment"),m,Map.of("currentPassword",m.password()))).andExpect(status().isOk()).andReturn());
        byte[] seed=decodeBase32(enrollment.path("secret").asText());String otp=com.mkservice.mkoperation.security.Totp.code(seed,Instant.now().getEpochSecond()/30,6);
        var codes=tree(mvc.perform(write(post("/api/me/security/activate"),m,Map.of("code",otp))).andExpect(status().isOk()).andReturn());assertEquals(8,codes.path("codes").size());
        mvc.perform(get("/api/me").session(m.session())).andExpect(status().isUnauthorized());
        var login=post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr("198.18.10.1");return r;}).param("username",m.user().getUsername()).param("password",m.password());
        mvc.perform(login).andExpect(status().isUnauthorized());String recovery=codes.path("codes").get(0).asText();
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr("198.18.10.2");return r;}).param("username",m.user().getUsername()).param("password",m.password()).param("otp",recovery)).andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr("198.18.10.3");return r;}).param("username",m.user().getUsername()).param("password",m.password()).param("otp",recovery)).andExpect(status().isUnauthorized());
        String stored=jdbc.queryForObject("SELECT recovery_hashes FROM user_second_factors WHERE user_id=?",String.class,m.user().getId());assertFalse(stored.contains(recovery));
    }
    static byte[] decodeBase32(String text){var out=new ByteArrayOutputStream();int buffer=0,bits=0;for(char c:text.toCharArray()){buffer=(buffer<<5)|"ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c);bits+=5;if(bits>=8){bits-=8;out.write((buffer>>bits)&255);}}return out.toByteArray();}

    @Test void agendaKeepsSuspendedSchedulesAndExcludesImmediateDeliveries()throws Exception{
        Person m=person(Role.MARKETING,true),other=person(Role.COORDINATION,false);course(other);var target=account(m.user(),false,null);
        var scheduled=create(m,"POST",null,List.of(target(target,null,false)),png(1));
        confirm(m,scheduled,Map.of("scheduledAt",Instant.now().plusSeconds(86400).toString()),200);
        var immediate=create(m,"POST",null,List.of(target(target,null,false)),png(2));confirm(m,immediate,Map.of(),200);
        mvc.perform(get("/api/workspace/publications?view=agenda").session(m.session())).andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(write(post("/api/publications/{id}/suspend",scheduled.path("id").asText()),m,Map.of())).andExpect(status().isOk());
        mvc.perform(get("/api/workspace/publications?view=agenda&status=SUSPENDED").session(m.session())).andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.content[0].destinations[0].status").value("SUSPENDED"));
        mvc.perform(get("/api/workspace/publications?view=agenda").session(other.session())).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    }
}
