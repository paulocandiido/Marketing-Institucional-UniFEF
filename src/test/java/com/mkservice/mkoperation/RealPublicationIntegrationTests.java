package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.integration.meta.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.AccessPrincipal;
import com.mkservice.mkoperation.service.PublicationExecutionDispatcher;
import com.mkservice.mkoperation.service.RealPublicationExecutor;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real execution state machine, security and database; every Meta call is mocked. */
@SpringBootTest(properties={"mkoperation.simulation.enabled=false", "mkoperation.scheduler.enabled=false",
        "mkoperation.real-publishing.worker-enabled=false","mkoperation.approvals.institutional-required=true"})
@ActiveProfiles("test")
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",
        matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class RealPublicationIntegrationTests {
    private static final String IG_ID="178400001";
    private static final String CONTAINER_ID="178500001";
    private static final String MEDIA_ID="178600001";
    private static final String SYNTHETIC_TOKEN="synthetic-real-adapter-token-"+UUID.randomUUID();
    private static final String SYNTHETIC_SECRET=UUID.randomUUID().toString();
    private static final String KEY=randomKey();
    private static final Set<String> SCOPES=Set.of("instagram_business_basic","instagram_business_content_publish");
    @Autowired private MockMvc mvc;
    @Autowired private jakarta.servlet.MultipartConfigElement multipartLimits;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private CourseRepository courses;
    @Autowired private InstagramAccountRepository accounts;
    @Autowired private UserCourseRepository links;
    @Autowired private PublicationStore publications;
    @Autowired private RealPublicationStore real;
    @Autowired private MetaConnectionStore connections;
    @Autowired private MetaTokenVault vault;
    @Autowired private RealPublicationExecutor executor;
    @Autowired private PublicationExecutionDispatcher dispatcher;
    @Autowired private com.mkservice.mkoperation.service.RealReconciliationService reconciliation;
    @MockitoBean private MetaGateway identity;
    @MockitoBean private MetaPublishingGateway meta;

    @DynamicPropertySource
    static void configureSyntheticMetaOnly(DynamicPropertyRegistry properties) {
        properties.add("mkoperation.meta.enabled",()->"true");
        properties.add("mkoperation.meta.instagram-app-id",()->"12345");
        properties.add("mkoperation.meta.instagram-app-secret",()->SYNTHETIC_SECRET);
        properties.add("mkoperation.meta.redirect-uri",()->"https://lab.example/api/meta/instagram/callback");
        properties.add("mkoperation.meta.graph-version",()->"v25.0");
        properties.add("mkoperation.meta.token-key",()->KEY);
        properties.add("mkoperation.real-publishing.enabled",()->"true");
        properties.add("mkoperation.real-publishing.allowed-usernames",()->"lab.course,lab.official");
        properties.add("mkoperation.real-publishing.public-base-uri",()->"https://lab.example");
        // Only this isolated suite opts in; every Meta operation is replaced by a mock.
        properties.add("mkoperation.real-publishing.stories-enabled",()->"true");
        properties.add("mkoperation.real-publishing.carousels-enabled",()->"true");
        properties.add("mkoperation.real-publishing.scheduling-enabled",()->"true");
        properties.add("mkoperation.real-publishing.reels-enabled",()->"true");
    }

    @BeforeEach
    void prepareOnlyIsolatedTestFixtures() {
        clean();
        accounts.deleteAllInBatch();
        reset(identity,meta);
    }

    @AfterEach
    void removeOnlyPublicationFixtures() { clean(); }

    @Test void servletAcceptsOneGigabyteOriginalsAndSpoolsThemToDisk(){
        assertEquals(com.mkservice.mkoperation.service.VideoSanitizer.MAX_UPLOAD_BYTES,multipartLimits.getMaxFileSize());
        assertTrue(multipartLimits.getMaxRequestSize()>multipartLimits.getMaxFileSize());
        assertEquals(0,multipartLimits.getFileSizeThreshold(),"Large originals must not be buffered in the heap");
    }

    @Test void preparesPngAndMixedCarouselBeforeSavingPreviewDigestAndApprovalVersion()throws Exception{
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        var first=new BufferedImage(600,1200,BufferedImage.TYPE_INT_ARGB);
        var graphics=first.createGraphics();graphics.setColor(java.awt.Color.RED);graphics.fillRect(0,0,600,1200);graphics.dispose();
        var png=new ByteArrayOutputStream();ImageIO.write(first,"png",png);
        String data="{\"title\":\"Adaptacao de midia\",\"format\":\"CAROUSEL\",\"caption\":\"Conteudo revisado\",\"mediaOrder\":[\"new:0\",\"new:1\"],\"destinations\":[{\"accountId\":\""+fixture.account().getId()+"\",\"requestApproval\":true}]}";
        var request=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/publications")
                .file(new org.springframework.mock.web.MockMultipartFile("data","data.json","application/json",data.getBytes(StandardCharsets.UTF_8)))
                .file(new org.springframework.mock.web.MockMultipartFile("files","portrait.png","image/png",png.toByteArray()))
                .file(new org.springframework.mock.web.MockMultipartFile("files","landscape.jpg","image/jpeg",jpeg(1200,600)))
                .with(user(new AccessPrincipal(fixture.publisher(),false))).with(csrf());
        var response=mvc.perform(request).andExpect(status().isCreated()).andReturn().getResponse();
        var saved=tools.jackson.databind.json.JsonMapper.builder().build().readTree(response.getContentAsByteArray());
        UUID id=UUID.fromString(saved.path("id").asText());
        var media=publications.media(id,1,true);assertEquals(2,media.size());
        for(var item:media){
            assertEquals("image/jpeg",item.contentType());
            var image=ImageIO.read(new java.io.ByteArrayInputStream(item.data()));
            assertEquals(600,image.getWidth());assertEquals(750,image.getHeight());
            assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(item.data())),item.digest());
            mvc.perform(get("/api/publications/"+id+"/media/"+item.id()).with(user(new AccessPrincipal(fixture.publisher(),false))))
                    .andExpect(status().isOk()).andExpect(content().bytes(item.data()));
        }
        com.mkservice.mkoperation.service.MediaSanitizer.validateRealPublication("CAROUSEL",media);
        assertEquals("DRAFT",saved.path("destinations").get(0).path("status").asText());
        verifyNoInteractions(meta);
    }

    private void clean() {
        for(String table:new String[]{"real_publication_receipts","real_publication_attempts","publication_attempts",
                "simulated_publication_receipts","publication_destinations","publication_media","publications",
                "instagram_oauth_states","instagram_connections"}) { jdbc.update("DELETE FROM "+table); }
    }

    @Test
    void reelWaitsForProcessingServesSignedRangesAndPublishesOnlyOnce()throws Exception{
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course","REEL");
        var url=new AtomicReference<String>();
        when(meta.createReel(anyString(),anyString(),anyString(),anyString())).thenAnswer(invocation->{url.set(invocation.getArgument(2));return CONTAINER_ID;});
        when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.IN_PROGRESS);
        executor.execute(fixture.destinationId());
        assertEquals("SENDING",destinationStatus(fixture));assertEquals(0,count("real_publication_receipts"));
        mvc.perform(head(URI.create(url.get()))).andExpect(status().isOk())
                .andExpect(header().longValue("Content-Length",fixture.jpeg().length)).andExpect(content().bytes(new byte[0]));
        mvc.perform(get(URI.create(url.get())).header("Range","bytes=0-31")).andExpect(status().isPartialContent())
                .andExpect(content().contentType("video/mp4")).andExpect(content().bytes(java.util.Arrays.copyOf(fixture.jpeg(),32)));
        mvc.perform(get(URI.create(tamperSignature(url.get())))).andExpect(status().isNotFound());
        verify(meta,never()).publish(anyString(),anyString(),anyString());
        when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.FINISHED);
        executor.continuePending(fixture.destinationId());executor.continuePending(fixture.destinationId());executor.execute(fixture.destinationId());
        assertEquals("PUBLISHED",destinationStatus(fixture));assertEquals(1,count("real_publication_receipts"));
        verify(meta,times(1)).createReel(anyString(),eq(IG_ID),anyString(),anyString());
        verify(meta,times(1)).publish(anyString(),eq(IG_ID),eq(CONTAINER_ID));
        verify(meta,never()).createImage(anyString(),anyString(),anyString(),anyString());
        mvc.perform(get(URI.create(url.get()))).andExpect(status().isNotFound());
    }
    @Test void unknownPublicationNeedsMetaEvidenceAndHumanConfirmationBeforeLinking()throws Exception{
        var fixture=unknownFixture();var destination=publications.destination(fixture.destinationId(),false).orElseThrow();
        var proof=new MetaPublishingGateway.PublishedMedia(MEDIA_ID,"https://www.instagram.com/p/TESTE/","lab.course",destination.caption(),"IMAGE","FEED",Instant.now());
        when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.PUBLISHED);
        when(meta.receipt(anyString(),anyString())).thenReturn(proof);when(meta.recent(anyString(),anyString(),anyBoolean(),any())).thenReturn(java.util.List.of(proof));
        as(fixture.publisher());
        try{
            assertEquals(1,reconciliation.candidates(fixture.destinationId(),1L).size());
            var request=new com.mkservice.mkoperation.service.RealReconciliationService.Request(1L,MEDIA_ID,"CONFIRMAR");
            assertEquals(MEDIA_ID,reconciliation.verify(fixture.destinationId(),request,false).mediaId());assertEquals("UNKNOWN",destinationStatus(fixture));
            reconciliation.verify(fixture.destinationId(),request,true);assertEquals("PUBLISHED",destinationStatus(fixture));assertEquals(1,count("real_publication_receipts"));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reconciliation.verify(fixture.destinationId(),request,true));
            verify(meta,times(1)).publish(anyString(),anyString(),anyString());assertNoPrivateValuesInAuditOrProblems(fixture);
        }finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
    }
    @Test void incompleteOrForeignEvidenceKeepsUnknownAndNeverAllowsRetry()throws Exception{
        var fixture=unknownFixture();var destination=publications.destination(fixture.destinationId(),false).orElseThrow();
        as(fixture.publisher());
        try{
            var request=new com.mkservice.mkoperation.service.RealReconciliationService.Request(1L,MEDIA_ID,"CONFIRMAR");
            when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.PUBLISHED);
            for(var evidence:java.util.List.of(
                    new MetaPublishingGateway.PublishedMedia(MEDIA_ID,"https://www.instagram.com/p/TESTE/","other.course",destination.caption(),"IMAGE","FEED",Instant.now()),
                    new MetaPublishingGateway.PublishedMedia(MEDIA_ID,"https://www.instagram.com/p/TESTE/","lab.course","Legenda de outro conteúdo","IMAGE","FEED",Instant.now()),
                    new MetaPublishingGateway.PublishedMedia(MEDIA_ID,"https://www.instagram.com/p/TESTE/","lab.course",destination.caption(),"IMAGE","FEED",Instant.now().minusSeconds(7200)),
                    new MetaPublishingGateway.PublishedMedia(MEDIA_ID,"https://outro.example/p/TESTE/","lab.course",destination.caption(),"IMAGE","FEED",Instant.now()),
                    new MetaPublishingGateway.PublishedMedia(MEDIA_ID,null,"lab.course"))){
                when(meta.receipt(anyString(),anyString())).thenReturn(evidence);
                assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reconciliation.verify(fixture.destinationId(),request,true));
                assertEquals("UNKNOWN",destinationStatus(fixture));assertEquals(0,count("real_publication_receipts"));
            }
        }finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
    }
    @Test void reconciliationRejectsWrongRoleVersionAndUnpublishedContainer()throws Exception{
        var fixture=unknownFixture();var request=new com.mkservice.mkoperation.service.RealReconciliationService.Request(1L,MEDIA_ID,"CONFIRMAR");
        as(fixture.owner());try{assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reconciliation.verify(fixture.destinationId(),request,true));}
        finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
        as(fixture.publisher());try{
            assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reconciliation.verify(fixture.destinationId(),new com.mkservice.mkoperation.service.RealReconciliationService.Request(2L,MEDIA_ID,"CONFIRMAR"),true));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reconciliation.verify(fixture.destinationId(),request,true));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reconciliation.verify(fixture.destinationId(),new com.mkservice.mkoperation.service.RealReconciliationService.Request(1L,MEDIA_ID,""),true));
            assertEquals("UNKNOWN",destinationStatus(fixture));
        }finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
    }
    private Fixture unknownFixture()throws Exception{
        var fixture=fixture(false,Role.MARKETING,"lab.course","POST");
        when(meta.publish(anyString(),anyString(),anyString())).thenThrow(new MetaPublishingException(MetaPublishingException.Reason.UNKNOWN_OUTCOME));
        executor.execute(fixture.destinationId());assertEquals("UNKNOWN",destinationStatus(fixture));return fixture;
    }
    private void as(User user){var principal=new AccessPrincipal(user,false);org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));}
    @Test
    void revocationDuringVideoProcessingInvalidatesTheSignedUrlAndPreventsDispatch()throws Exception{
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course","REEL");
        var url=new AtomicReference<String>();
        when(meta.createReel(anyString(),anyString(),anyString(),anyString())).thenAnswer(invocation->{url.set(invocation.getArgument(2));return CONTAINER_ID;});
        when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.IN_PROGRESS);
        executor.execute(fixture.destinationId());
        var publisher=users.findById(fixture.publisher().getId()).orElseThrow();publisher.changePublishingPermissions(false,false);users.saveAndFlush(publisher);
        mvc.perform(get(URI.create(url.get())).header("Range","bytes=0-31")).andExpect(status().isNotFound());
        executor.continuePending(fixture.destinationId());assertEquals("SUSPENDED",destinationStatus(fixture));
        verify(meta,never()).publish(anyString(),anyString(),anyString());assertEquals(0,count("real_publication_receipts"));
    }
    @Test
    void officialReelNeedsDirectionApprovalAndAmbiguousVideoPublicationCannotRetry()throws Exception{
        Fixture fixture=fixture(true,Role.MARKETING,"lab.official","REEL");
        executor.execute(fixture.destinationId());assertEquals("SUSPENDED",destinationStatus(fixture));verifyNoInteractions(meta);
        publications.decide(fixture.destinationId(),true,fixture.owner().getId(),1,"Reel aprovado");schedule(fixture,"REAL");
        when(meta.publish(anyString(),anyString(),anyString())).thenThrow(new MetaPublishingException(MetaPublishingException.Reason.UNKNOWN_OUTCOME));
        executor.execute(fixture.destinationId());executor.execute(fixture.destinationId());executor.continuePending(fixture.destinationId());
        assertEquals("UNKNOWN",destinationStatus(fixture));assertEquals(0,count("real_publication_receipts"));
        verify(meta,times(1)).createReel(anyString(),anyString(),anyString(),anyString());
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());assertNoPrivateValuesInAuditOrProblems(fixture);
    }

    @Test
    void businessStoryUsesItsOwnContainerAndNeverSendsTheReviewTextAsAFeedCaption() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course","STORY");
        executor.execute(fixture.destinationId());
        assertEquals("PUBLISHED",destinationStatus(fixture));
        verify(meta,times(1)).createStory(anyString(),eq(IG_ID),anyString());
        verify(meta,never()).createImage(anyString(),anyString(),anyString(),anyString());
    }

    @Test
    void creatorStoryIsBlockedBeforeCreatingAContainer() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course","STORY");
        when(identity.identity(anyString())).thenReturn(new MetaGateway.Identity(IG_ID,"lab.course","MEDIA_CREATOR"));
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verifyNoInteractions(meta);
    }

    @Test
    void officialStoryStillRequiresAnApprovalForTheExactRevision() throws Exception {
        Fixture fixture=fixture(true,Role.MARKETING,"lab.official","STORY");
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));verifyNoInteractions(meta);
        publications.decide(fixture.destinationId(),true,fixture.owner().getId(),1,"Story aprovado");
        schedule(fixture,"REAL");executor.execute(fixture.destinationId());
        assertEquals("PUBLISHED",destinationStatus(fixture));
    }

    @Test
    void carouselWaitsForAllChildrenAndPublishesExactlyOneParentInApprovedOrder() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course","CAROUSEL");
        when(meta.container(anyString(),eq("178510002"))).thenReturn(MetaPublishingGateway.ContainerState.IN_PROGRESS);
        executor.execute(fixture.destinationId());
        assertEquals("SENDING",destinationStatus(fixture));
        var children=real.children(fixture.destinationId(),real.find(fixture.destinationId(),false).orElseThrow().key());
        assertEquals(java.util.List.of("178510001","178510002","178510003"),children.stream().map(RealPublicationStore.CarouselItem::containerId).toList());
        verify(meta,never()).createCarousel(anyString(),anyString(),anyList(),anyString());
        verify(meta,never()).publish(anyString(),anyString(),anyString());
        when(meta.container(anyString(),eq("178510002"))).thenReturn(MetaPublishingGateway.ContainerState.FINISHED);
        executor.continuePending(fixture.destinationId());executor.continuePending(fixture.destinationId());executor.execute(fixture.destinationId());
        assertEquals("PUBLISHED",destinationStatus(fixture));
        verify(meta,times(3)).createCarouselItem(anyString(),eq(IG_ID),anyString());
        verify(meta,times(1)).createCarousel(anyString(),eq(IG_ID),eq(java.util.List.of("178510001","178510002","178510003")),anyString());
        verify(meta,times(1)).publish(anyString(),eq(IG_ID),eq(CONTAINER_ID));
        assertEquals(1,count("real_publication_receipts"));
    }

    @Test
    void failedCarouselChildNeverCreatesOrPublishesTheParent() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course","CAROUSEL");
        when(meta.container(anyString(),eq("178510002"))).thenReturn(MetaPublishingGateway.ContainerState.ERROR);
        executor.execute(fixture.destinationId());executor.continuePending(fixture.destinationId());
        assertEquals("FAILED",destinationStatus(fixture));
        assertTrue(publications.problems(fixture.destinationId()).toString().contains("imagem 2"));
        verify(meta,never()).createCarousel(anyString(),anyString(),anyList(),anyString());
        verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test
    void suspensionBetweenCarouselChildrenPreventsParentAndFinalDispatch() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course","CAROUSEL");
        when(meta.createCarouselItem(anyString(),anyString(),anyString())).thenAnswer(invocation->{publications.suspend(fixture.publicationId());return "178510001";});
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verify(meta,times(1)).createCarouselItem(anyString(),anyString(),anyString());
        verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test
    void lostCarouselPublishAcknowledgementIsUnknownAndCannotRecreateTheAlbum() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course","CAROUSEL");
        when(meta.publish(anyString(),anyString(),anyString())).thenThrow(new MetaPublishingException(MetaPublishingException.Reason.UNKNOWN_OUTCOME));
        executor.execute(fixture.destinationId());executor.execute(fixture.destinationId());executor.continuePending(fixture.destinationId());
        assertEquals("UNKNOWN",destinationStatus(fixture));
        assertEquals(0,count("real_publication_receipts"));
        verify(meta,times(3)).createCarouselItem(anyString(),anyString(),anyString());
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());
    }

    @Test
    void realScheduledConfirmationDoesNotSendBeforeItsTimeAndNeedsNoSecondConfirmation() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        jdbc.update("UPDATE publication_destinations SET status='READY' WHERE id=?",fixture.destinationId());
        mvc.perform(post("/api/publications/"+fixture.publicationId()+"/confirm").with(user(new AccessPrincipal(fixture.publisher(),false))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1,\"confirmation\":\"CONFIRMAR\",\"mode\":\"REAL\",\"retryFailures\":false,\"acknowledgeDuplicates\":false,\"failAccounts\":[],\"unknownAccounts\":[],\"scheduledAt\":\""+Instant.now().plusSeconds(600)+"\"}"))
                .andDo(result->assertEquals(200,result.getResponse().getStatus(),result.getResponse().getContentAsString()))
                .andExpect(jsonPath("$.destinations[0].status").value("SCHEDULED"));
        executor.execute(fixture.destinationId());
        assertFalse(publications.dueReal().contains(fixture.destinationId()));verifyNoInteractions(meta,identity);
        jdbc.update("UPDATE publication_destinations SET scheduled_at=CURRENT_TIMESTAMP-INTERVAL '1 second' WHERE id=?",fixture.destinationId());
        for(var id:publications.dueReal()){dispatcher.execute(id);}
        assertEquals("PUBLISHED",destinationStatus(fixture));
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());
    }

    @Test
    void scheduledRealDestinationRechecksApprovalVersionAtExecution() throws Exception {
        Fixture fixture=fixture(true,Role.MARKETING,"lab.official");
        publications.decide(fixture.destinationId(),true,fixture.owner().getId(),1,"Aprovado");
        schedule(fixture,"REAL");
        jdbc.update("UPDATE publications SET content_revision=2 WHERE id=?",fixture.publicationId());
        for(var id:publications.dueReal()){dispatcher.execute(id);}
        assertEquals("SUSPENDED",destinationStatus(fixture));verifyNoInteractions(meta,identity);
    }

    @Test
    void scheduledSuspensionExcludesTheDestinationFromRealQueue() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        publications.suspend(fixture.publicationId());
        assertFalse(publications.dueReal().contains(fixture.destinationId()));
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));verifyNoInteractions(meta,identity);
    }

    @Test
    void successfulMetaAcknowledgementCreatesOneRealReceiptAndCannotBePublishedTwice() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        executor.execute(fixture.destinationId());
        executor.execute(fixture.destinationId());
        assertEquals("PUBLISHED",destinationStatus(fixture));
        assertEquals(MEDIA_ID,publications.realReceipt(fixture.destinationId()).orElseThrow().metaMediaId());
        assertEquals("https://www.instagram.com/p/TESTE/",publications.realReceipt(fixture.destinationId()).orElseThrow().permalink());
        assertEquals(0,count("simulated_publication_receipts"));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM publication_attempts WHERE destination_id=? AND simulated=false AND status='PUBLISHED'",Integer.class,fixture.destinationId()));
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());
        assertNoPrivateValuesInAuditOrProblems(fixture);
    }

    @Test
    void explicitLegacySimulationNeverCallsTheRealGateway() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        jdbc.update("UPDATE publication_destinations SET execution_mode='SIMULATION' WHERE id=?",fixture.destinationId());
        dispatcher.execute(fixture.destinationId());
        executor.execute(fixture.destinationId());
        assertEquals("SCHEDULED",destinationStatus(fixture));
        assertEquals(0,count("real_publication_attempts"));
        verifyNoInteractions(meta,identity);
    }

    @Test
    void officialProfileCannotPublishWithoutDirectionApprovalForThatVersion() throws Exception {
        Fixture fixture=fixture(true,Role.MARKETING,"lab.official");
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verifyNoInteractions(meta,identity);
        publications.decide(fixture.destinationId(),true,fixture.owner().getId(),1,"Aprovado somente para o teste");
        schedule(fixture,"REAL");
        executor.execute(fixture.destinationId());
        assertEquals("PUBLISHED",destinationStatus(fixture));
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());
    }

    @Test
    void directionAndCoordinationCannotExecuteEvenAnApprovedOfficialPublication() throws Exception {
        for(Role role:new Role[]{Role.MANAGEMENT,Role.COORDINATION}) {
            Fixture fixture=fixture(true,role,"lab.official");
            publications.decide(fixture.destinationId(),true,fixture.owner().getId(),1,"Aprovação de teste");
            schedule(fixture,"REAL");
            executor.execute(fixture.destinationId());
            assertEquals("SUSPENDED",destinationStatus(fixture));
            clean();accounts.deleteAllInBatch();
        }
        verifyNoInteractions(meta,identity);
    }

    @Test
    void revokedAccessBlocksBeforeAnyNetworkEffect() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        jdbc.update("UPDATE app_users SET active=false,access_version=access_version+1 WHERE id=?",fixture.publisher().getId());
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verifyNoInteractions(meta,identity);
    }

    @Test
    void withdrawnPublicationPermissionBlocksBeforeAnyNetworkEffect() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        jdbc.update("UPDATE app_users SET can_publish=false,publishing_version=publishing_version+1 WHERE id=?",fixture.publisher().getId());
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verifyNoInteractions(meta,identity);
    }

    @Test
    void expiredConnectionAndUnlistedProfileNeverReachMeta() throws Exception {
        Fixture expired=fixture(false,Role.MARKETING,"lab.course");
        jdbc.update("UPDATE instagram_connections SET token_expires_at=? WHERE account_id=?",
                Timestamp.from(Instant.now().minusSeconds(60)),expired.account().getId());
        executor.execute(expired.destinationId());
        assertEquals("SUSPENDED",destinationStatus(expired));
        clean();accounts.deleteAllInBatch();
        Fixture unlisted=fixture(false,Role.MARKETING,"lab.unlisted");
        executor.execute(unlisted.destinationId());
        assertEquals("SUSPENDED",destinationStatus(unlisted));
        verifyNoInteractions(meta,identity);
    }

    @Test
    void revocationDuringImagePreparationPreventsTheFinalPublish() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.createImage(anyString(),anyString(),anyString(),anyString())).thenAnswer(invocation->{
            jdbc.update("UPDATE app_users SET active=false,access_version=access_version+1 WHERE id=?",fixture.publisher().getId());
            return CONTAINER_ID;
        });
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test
    void suspensionDuringImagePreparationPreventsTheFinalPublish() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.createImage(anyString(),anyString(),anyString(),anyString())).thenAnswer(invocation->{
            publications.suspend(fixture.publicationId());
            return CONTAINER_ID;
        });
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test
    void disconnectionDuringImagePreparationPreventsTheFinalPublish() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.createImage(anyString(),anyString(),anyString(),anyString())).thenAnswer(invocation->{
            connections.invalidate(fixture.account().getId());
            return CONTAINER_ID;
        });
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test
    void timeoutAfterPublishIsUnknownAndCannotBeDowngradedToRetryableFailure() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.publish(anyString(),anyString(),anyString())).thenThrow(new MetaPublishingException(MetaPublishingException.Reason.UNKNOWN_OUTCOME));
        executor.execute(fixture.destinationId());
        assertEquals("UNKNOWN",destinationStatus(fixture));
        var attempt=real.find(fixture.destinationId(),false).orElseThrow();
        assertFalse(real.outcome(fixture.destinationId(),attempt.key(),"FAILED","PUBLISHING","LATE_FAILURE","Falha tardia"));
        executor.execute(fixture.destinationId());
        executor.continuePending(fixture.destinationId());
        assertEquals("UNKNOWN",destinationStatus(fixture));
        assertEquals(0,count("real_publication_receipts"));
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());
    }

    @Test
    void receiptLookupFailureCannotEraseAnAcknowledgedMetaMediaId() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.publish(anyString(),anyString(),anyString())).thenReturn(new MetaPublishingGateway.PublishedMedia(MEDIA_ID,null,null));
        when(meta.receipt(anyString(),anyString())).thenThrow(new MetaPublishingException(MetaPublishingException.Reason.UNAVAILABLE));
        executor.execute(fixture.destinationId());
        assertEquals("PUBLISHED",destinationStatus(fixture));
        assertEquals(MEDIA_ID,publications.realReceipt(fixture.destinationId()).orElseThrow().metaMediaId());
        assertNull(publications.realReceipt(fixture.destinationId()).orElseThrow().permalink());
        executor.execute(fixture.destinationId());
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());
    }

    @Test
    void signedMediaIsPrivateUnlessTheExactActiveAttemptCapabilityIsPresented() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        AtomicReference<String> signedUrl=new AtomicReference<>();
        mvc.perform(get("/api/publications/"+fixture.publicationId()+"/media/"+fixture.mediaId()))
                .andExpect(status().isUnauthorized());
        mvc.perform(head("/api/publications/"+fixture.publicationId()+"/media/"+fixture.mediaId()))
                .andExpect(status().isUnauthorized());
        when(meta.createImage(anyString(),anyString(),anyString(),anyString())).thenAnswer(invocation->{
            String url=invocation.getArgument(2,String.class);signedUrl.set(url);
            mvc.perform(get(URI.create(url)).secure(true)).andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_JPEG)).andExpect(content().bytes(fixture.jpeg()));
            mvc.perform(head(URI.create(url)).secure(true)).andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                    .andExpect(header().longValue("Content-Length",fixture.jpeg().length)).andExpect(content().bytes(new byte[0]));
            mvc.perform(get(URI.create(tamperSignature(url))).secure(true)).andExpect(status().isNotFound());
            mvc.perform(head(URI.create(tamperSignature(url))).secure(true)).andExpect(status().isNotFound());
            mvc.perform(head(URI.create(url.replaceAll("expires=[0-9]+","expires=1"))).secure(true)).andExpect(status().isNotFound());
            return CONTAINER_ID;
        });
        executor.execute(fixture.destinationId());
        assertNotNull(signedUrl.get());
        assertEquals("PUBLISHED",destinationStatus(fixture));
        mvc.perform(get(URI.create(signedUrl.get())).secure(true)).andExpect(status().isNotFound());
        mvc.perform(head(URI.create(signedUrl.get())).secure(true)).andExpect(status().isNotFound());
    }

    @Test
    void disconnectImmediatelyInvalidatesAnOtherwiseValidMediaCapability() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.createImage(anyString(),anyString(),anyString(),anyString())).thenAnswer(invocation->{
            URI url=URI.create(invocation.getArgument(2,String.class));
            mvc.perform(get(url).secure(true)).andExpect(status().isOk());
            connections.invalidate(fixture.account().getId());
            mvc.perform(get(url).secure(true)).andExpect(status().isNotFound());
            mvc.perform(head(url).secure(true)).andExpect(status().isNotFound());
            return CONTAINER_ID;
        });
        executor.execute(fixture.destinationId());
        assertEquals("SUSPENDED",destinationStatus(fixture));
        verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test void preparationReportsNumericMetaFailureInsteadOfBlamingEveryImage()throws Exception{
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.createImage(anyString(),anyString(),anyString(),anyString())).thenThrow(new MetaPublishingException(MetaPublishingException.Reason.REJECTED,9004,2207052));
        executor.execute(fixture.destinationId());
        assertEquals("FAILED",destinationStatus(fixture));
        assertEquals("MEDIA",jdbc.queryForObject("SELECT stage FROM publication_attempts WHERE destination_id=?",String.class,fixture.destinationId()));
        assertEquals("META_API_9004_2207052",jdbc.queryForObject("SELECT code FROM publication_attempts WHERE destination_id=?",String.class,fixture.destinationId()));
        assertTrue(publications.destination(fixture.destinationId(),false).orElseThrow().problem().contains("baixar a mídia"));
        assertNoPrivateValuesInAuditOrProblems(fixture);verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test void recentlyReadyContainersCanPublishWithoutWaitingAnExtraMinute()throws Exception{
        var cadence=RealPublicationExecutor.class.getMethod("poll").getAnnotation(org.springframework.scheduling.annotation.Scheduled.class);
        assertTrue(cadence.fixedDelay()>0&&cadence.fixedDelay()<=5000,"Local queue must not add another minute after a check becomes eligible");
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.IN_PROGRESS);
        executor.execute(fixture.destinationId());
        assertEquals("SENDING",destinationStatus(fixture));
        assertFalse(real.pending().contains(fixture.destinationId()));
        jdbc.update("UPDATE real_publication_attempts SET last_updated_at=CURRENT_TIMESTAMP-INTERVAL '4 seconds' WHERE destination_id=?",fixture.destinationId());
        assertFalse(real.pending().contains(fixture.destinationId()));
        jdbc.update("UPDATE real_publication_attempts SET last_updated_at=CURRENT_TIMESTAMP-INTERVAL '6 seconds' WHERE destination_id=?",fixture.destinationId());
        assertTrue(real.pending().contains(fixture.destinationId()));
        when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.FINISHED);
        for(var id:real.pending())executor.continuePending(id);
        assertEquals("PUBLISHED",destinationStatus(fixture));
        assertFalse(real.pending().contains(fixture.destinationId()));
        executor.continuePending(fixture.destinationId());
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());
    }

    @Test void slowPreparationsKeepTheOneMinuteCooldown()throws Exception{
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.IN_PROGRESS);
        executor.execute(fixture.destinationId());
        jdbc.update("UPDATE real_publication_attempts SET started_at=CURRENT_TIMESTAMP-INTERVAL '40 seconds',last_updated_at=CURRENT_TIMESTAMP-INTERVAL '6 seconds' WHERE destination_id=?",fixture.destinationId());
        assertFalse(real.pending().contains(fixture.destinationId()));
        jdbc.update("UPDATE real_publication_attempts SET started_at=CURRENT_TIMESTAMP-INTERVAL '90 seconds',last_updated_at=CURRENT_TIMESTAMP-INTERVAL '59 seconds' WHERE destination_id=?",fixture.destinationId());
        assertFalse(real.pending().contains(fixture.destinationId()));
        jdbc.update("UPDATE real_publication_attempts SET last_updated_at=CURRENT_TIMESTAMP-INTERVAL '61 seconds' WHERE destination_id=?",fixture.destinationId());
        assertTrue(real.pending().contains(fixture.destinationId()));
        executor.continuePending(fixture.destinationId());
        assertFalse(real.pending().contains(fixture.destinationId()));
        assertEquals("SENDING",destinationStatus(fixture));
        verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test void unavailableStatusBacksOffDurablyEvenInTheFastWindow()throws Exception{
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.container(anyString(),anyString())).thenThrow(new MetaPublishingException(MetaPublishingException.Reason.UNAVAILABLE));
        executor.execute(fixture.destinationId());
        assertEquals("SENDING",destinationStatus(fixture));
        assertEquals("PREPARING",real.find(fixture.destinationId(),false).orElseThrow().state());
        jdbc.update("UPDATE real_publication_attempts SET last_updated_at=CURRENT_TIMESTAMP-INTERVAL '6 seconds' WHERE destination_id=?",fixture.destinationId());
        assertFalse(real.pending().contains(fixture.destinationId()),"A service error must not use the fast initial cadence");
        jdbc.update("UPDATE real_publication_attempts SET started_at=CURRENT_TIMESTAMP-INTERVAL '90 seconds',last_updated_at=CURRENT_TIMESTAMP-INTERVAL '61 seconds' WHERE destination_id=?",fixture.destinationId());
        jdbc.update("UPDATE publication_attempts SET attempted_at=CURRENT_TIMESTAMP-INTERVAL '59 seconds' WHERE destination_id=?",fixture.destinationId());
        assertFalse(real.pending().contains(fixture.destinationId()));
        // Both the current attempt and its error are old enough; no in-memory timer is needed.
        jdbc.update("UPDATE real_publication_attempts SET started_at=CURRENT_TIMESTAMP-INTERVAL '90 seconds',last_updated_at=CURRENT_TIMESTAMP-INTERVAL '61 seconds' WHERE destination_id=?",fixture.destinationId());
        jdbc.update("UPDATE publication_attempts SET attempted_at=CURRENT_TIMESTAMP-INTERVAL '61 seconds' WHERE destination_id=?",fixture.destinationId());
        assertTrue(real.pending().contains(fixture.destinationId()));
        doReturn(MetaPublishingGateway.ContainerState.FINISHED).when(meta).container(anyString(),anyString());
        executor.continuePending(fixture.destinationId());
        assertEquals("PUBLISHED",destinationStatus(fixture));
        assertNoPrivateValuesInAuditOrProblems(fixture);
        verify(meta,times(1)).createImage(anyString(),anyString(),anyString(),anyString());
        verify(meta,times(1)).publish(anyString(),anyString(),anyString());
    }

    @Test void identityFailureIsReportedAsAuthorizationWithoutCallingMediaCreation()throws Exception{
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(identity.identity(anyString())).thenThrow(new MetaGatewayException(MetaGatewayException.Reason.AUTHORIZATION));
        executor.execute(fixture.destinationId());
        assertEquals("FAILED",destinationStatus(fixture));
        assertEquals("AUTHORIZATION",jdbc.queryForObject("SELECT stage FROM publication_attempts WHERE destination_id=?",String.class,fixture.destinationId()));
        assertEquals("META_IDENTITY_AUTHORIZATION",jdbc.queryForObject("SELECT code FROM publication_attempts WHERE destination_id=?",String.class,fixture.destinationId()));
        verifyNoInteractions(meta);assertNoPrivateValuesInAuditOrProblems(fixture);
    }

    @Test void unexpectedPreparationFailureNeverCopiesExceptionTextOrPretendsMetaRejectedMedia()throws Exception{
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        when(meta.createImage(anyString(),anyString(),anyString(),anyString())).thenThrow(new IllegalStateException(SYNTHETIC_TOKEN+" https://private.example/secret"));
        executor.execute(fixture.destinationId());
        assertEquals("FAILED",destinationStatus(fixture));
        assertEquals("MEDIA_PREPARATION_INTERNAL_FAILED",jdbc.queryForObject("SELECT code FROM publication_attempts WHERE destination_id=?",String.class,fixture.destinationId()));
        assertNoPrivateValuesInAuditOrProblems(fixture);verify(meta,never()).publish(anyString(),anyString(),anyString());
    }

    @Test
    void coordinatorHistoryIncludesOnlyRealSuccessesInTheirOwnCourse() throws Exception {
        Fixture fixture=fixture(false,Role.MARKETING,"lab.course");
        User coordinator=person(Role.COORDINATION,false);
        User otherCoordinator=person(Role.COORDINATION,false);
        links.saveAndFlush(new UserCourse(coordinator,fixture.course()));
        executor.execute(fixture.destinationId());
        mvc.perform(get("/api/publications/published").with(user(new AccessPrincipal(coordinator,false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].destinations.length()").value(1))
                .andExpect(jsonPath("$.content[0].destinations[0].status").value("PUBLISHED"))
                .andExpect(jsonPath("$.content[0].destinations[0].metaMediaId").value(MEDIA_ID))
                .andExpect(jsonPath("$.content[0].destinations[0].publisherName").value(fixture.publisher().getName()))
                .andExpect(jsonPath("$.content[0].destinations[0].completedAt").isNotEmpty())
                .andExpect(jsonPath("$.content[0].canPublish").value(false));
        mvc.perform(get("/api/publications/published").with(user(new AccessPrincipal(otherCoordinator,false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(0));
        mvc.perform(get("/api/publications/published/"+fixture.publicationId()).with(user(new AccessPrincipal(otherCoordinator,false))))
                .andExpect(status().isForbidden());
    }

    private Fixture fixture(boolean official,Role publisherRole,String username) throws Exception {
        return fixture(official,publisherRole,username,"POST");
    }
    private Fixture fixture(boolean official,Role publisherRole,String username,String format) throws Exception {
        User owner=person(Role.MANAGEMENT,false);
        User publisher=person(publisherRole,publisherRole==Role.MARKETING);
        User creator=publisherRole==Role.MARKETING?publisher:person(Role.MARKETING,false);
        Course course=official?null:courses.saveAndFlush(new Course("Curso de teste real "+UUID.randomUUID()));
        InstagramAccount account=accounts.saveAndFlush(new InstagramAccount(official?InstagramAccountType.INSTITUTIONAL:InstagramAccountType.COURSE,
                course,username,"Perfil do laboratório",owner));
        UUID publicationId=UUID.randomUUID(),mediaId=UUID.randomUUID(),destinationId=UUID.randomUUID();
        byte[] jpeg;
        if(format.equals("REEL")){try(var input=getClass().getResourceAsStream("/media/reel-valid.mp4")){jpeg=input.readAllBytes();}}
        else{jpeg=jpeg(format.equals("STORY")?360:320,format.equals("STORY")?640:320);}
        String caption="Publicação controlada de teste "+publicationId;
        publications.create(publicationId,"Teste de publicação real",format,caption,creator.getId(),"MARKETING",null);
        String digest=digest(jpeg);
        publications.addMedia(new PublicationStore.Media(mediaId,publicationId,1,0,format.equals("REEL")?"video/mp4":"image/jpeg",jpeg,digest));
        if(format.equals("CAROUSEL")){for(int i=1;i<3;i++){publications.addMedia(new PublicationStore.Media(UUID.randomUUID(),publicationId,1,i,"image/jpeg",jpeg,digest));}}
        publications.addDestination(destinationId,publicationId,account.getId(),1,caption,digest((format+"\0"+caption+"\0"+digest).getBytes(StandardCharsets.UTF_8)),official?"MANAGEMENT":"NONE");
        publications.submit(publicationId,creator.getId());
        connections.save(account.getId(),IG_ID,username,vault.encrypt(account.getId(),IG_ID,SYNTHETIC_TOKEN),
                Instant.now().minus(2,ChronoUnit.DAYS),Instant.now().plus(10,ChronoUnit.DAYS),SCOPES,owner.getId(),Instant.now());
        Fixture fixture=new Fixture(publicationId,destinationId,mediaId,account,course,publisher,owner,jpeg);
        schedule(fixture,"REAL");
        when(identity.identity(anyString())).thenReturn(new MetaGateway.Identity(IG_ID,username,"BUSINESS"));
        when(meta.createImage(anyString(),anyString(),anyString(),anyString())).thenReturn(CONTAINER_ID);
        when(meta.createReel(anyString(),anyString(),anyString(),anyString())).thenReturn(CONTAINER_ID);
        when(meta.createStory(anyString(),anyString(),anyString())).thenReturn(CONTAINER_ID);
        var childIds=new java.util.concurrent.atomic.AtomicInteger();
        when(meta.createCarouselItem(anyString(),anyString(),anyString())).thenAnswer(invocation->"17851000"+childIds.incrementAndGet());
        when(meta.createCarousel(anyString(),anyString(),anyList(),anyString())).thenReturn(CONTAINER_ID);
        when(meta.container(anyString(),anyString())).thenReturn(MetaPublishingGateway.ContainerState.FINISHED);
        when(meta.publish(anyString(),anyString(),anyString())).thenReturn(new MetaPublishingGateway.PublishedMedia(MEDIA_ID,null,username));
        when(meta.receipt(anyString(),anyString())).thenReturn(new MetaPublishingGateway.PublishedMedia(MEDIA_ID,"https://www.instagram.com/p/TESTE/",username));
        return fixture;
    }

    private User person(Role role,boolean canPublish) {
        String suffix=UUID.randomUUID().toString().replace("-","");
        User value=new User("Pessoa sintética "+role,"real_it_"+suffix,"real_it_"+suffix+"@example.invalid",role,"synthetic-hash-not-used-for-login");
        if(role==Role.MARKETING)value.changePublishingPermissions(canPublish,false);
        return users.saveAndFlush(value);
    }
    private void schedule(Fixture fixture,String mode) {
        publications.schedule(fixture.destinationId(),fixture.publisher().getId(),fixture.publisher().getAccessVersion(),
                fixture.publisher().getPublishingVersion(),1,Instant.now().minusSeconds(1),false,"SUCCESS",mode);
    }
    private String destinationStatus(Fixture fixture) { return publications.destination(fixture.destinationId(),false).orElseThrow().status(); }
    private int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM "+table,Integer.class); }
    private void assertNoPrivateValuesInAuditOrProblems(Fixture fixture) {
        String audit=jdbc.queryForList("SELECT details FROM audit_logs WHERE resource_id=?",String.class,fixture.publicationId()).toString();
        String problems=publications.problems(fixture.destinationId()).toString();
        for(String value:new String[]{SYNTHETIC_TOKEN,SYNTHETIC_SECRET,KEY}) {
            assertFalse(audit.contains(value));assertFalse(problems.contains(value));
        }
    }
    private static String tamperSignature(String url) {
        URI uri=URI.create(url);
        Map<String,String> values=java.util.Arrays.stream(uri.getRawQuery().split("&")).map(part->part.split("=",2))
                .collect(java.util.stream.Collectors.toMap(part->part[0],part->URLDecoder.decode(part[1],StandardCharsets.UTF_8)));
        String signature=values.get("signature");
        return url.replace("signature="+signature,"signature="+(signature.startsWith("A")?"B":"A")+signature.substring(1));
    }
    private static byte[] jpeg() throws Exception {
        return jpeg(320,320);
    }
    private static byte[] jpeg(int width,int height) throws Exception {
        BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output=new ByteArrayOutputStream();ImageIO.write(image,"jpeg",output);return output.toByteArray();
    }
    private static String digest(byte[] value) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
    private static String randomKey() { byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);return Base64.getEncoder().encodeToString(bytes); }
    private record Fixture(UUID publicationId,UUID destinationId,UUID mediaId,InstagramAccount account,Course course,
            User publisher,User owner,byte[] jpeg) { }
}
