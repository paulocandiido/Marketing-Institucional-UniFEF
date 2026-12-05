package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.AccessPrincipal;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"mkoperation.simulation.enabled=true","mkoperation.scheduler.enabled=false"})
@ActiveProfiles("test") @AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class SharedMediaInboxIntegrationTests {
    static final Path temporary=createTemporary();
    static Path createTemporary(){try{return Files.createTempDirectory("mkop-shared-media-test-");}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){registry.add("mkoperation.shared-media.directory",temporary::toString);}
    @Autowired MockMvc mvc;@Autowired UserRepository users;@Autowired CourseRepository courses;
    @Autowired InstagramAccountRepository accounts;@Autowired JdbcTemplate jdbc;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.mkservice.mkoperation.service.MediaSanitizer images;
    final JsonMapper json=JsonMapper.builder().build();
    @BeforeEach @AfterEach void clear()throws Exception{try(var files=Files.list(temporary)){for(Path path:files.toList())Files.delete(path);}}
    @AfterAll static void finish()throws Exception{Files.delete(temporary);}
    User person(Role role){String suffix=UUID.randomUUID().toString().replace("-","");return users.saveAndFlush(new User("Pessoa "+suffix,"s_"+suffix,suffix+"@example.invalid",role,"{test}unused-hash"));}
    AccessPrincipal principal(User person){return new AccessPrincipal(person,false);}
    MockMultipartFile photo()throws Exception{return new MockMultipartFile("files","arquivo-sem-extensao","application/octet-stream",PublicationWorkflowIntegrationTests.png(1));}
    JsonNode receive(User owner,MockMultipartFile...files)throws Exception{
        var request=multipart("/api/incoming-media").param("title","Material recebido").param("text","Legenda para revisar");for(var file:files)request.file(file);
        return json.readTree(mvc.perform(request.with(user(principal(owner))).with(csrf())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    int publications(){return jdbc.queryForObject("SELECT COUNT(*) FROM publications",Integer.class);}
    @Test void intakeRequiresAuthenticationMarketingAndCsrf()throws Exception{
        mvc.perform(get("/api/incoming-media")).andExpect(status().isUnauthorized());
        for(Role role:List.of(Role.MANAGEMENT,Role.COORDINATION))mvc.perform(multipart("/api/incoming-media").file(photo()).with(user(principal(person(role)))).with(csrf())).andExpect(status().isForbidden());
        User owner=person(Role.MARKETING);
        mvc.perform(multipart("/api/incoming-media").file(photo()).with(user(principal(owner)))).andExpect(status().isForbidden());
        var item=receive(owner,photo());
        mvc.perform(delete("/api/incoming-media/"+item.path("id").asText()).with(user(principal(owner)))).andExpect(status().isForbidden());
        mvc.perform(post("/share-inbox").contentType(MediaType.MULTIPART_FORM_DATA)).andExpect(status().isForbidden());
    }
    @Test void photoHasPrivatePreviewButCreatesNoPublicationOrDestination()throws Exception{
        User owner=person(Role.MARKETING);int before=publications();int destinations=jdbc.queryForObject("SELECT COUNT(*) FROM publication_destinations",Integer.class);
        var item=receive(owner,photo());assertEquals("POST",item.path("format").asText());
        assertEquals(before,publications());assertEquals(destinations,jdbc.queryForObject("SELECT COUNT(*) FROM publication_destinations",Integer.class));
        String media=item.path("media").get(0).path("url").asText();
        mvc.perform(get(media).with(user(principal(owner)))).andExpect(status().isOk()).andExpect(content().contentType("image/png")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff"));
        mvc.perform(get(media)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/incoming-media").with(user(principal(owner)))).andExpect(jsonPath("$[0].title").value("Material recebido"));
    }
    @Test void multiplePhotosKeepOrderAndBecomeCarousel()throws Exception{
        User owner=person(Role.MARKETING);var item=receive(owner,photo(),new MockMultipartFile("files","two.png","image/png",PublicationWorkflowIntegrationTests.png(2)));
        assertEquals("CAROUSEL",item.path("format").asText());assertEquals(2,item.path("media").size());
        assertEquals(0,item.path("media").get(0).path("position").asInt());assertEquals(1,item.path("media").get(1).path("position").asInt());
    }
    @Test void photosVideoWithoutFilenameExtensionIsVerifiedAndBecomesMp4()throws Exception{
        User owner=person(Role.MARKETING);var item=receive(owner,new MockMultipartFile("files","FullSizeRender","video/quicktime",PublicationWorkflowIntegrationTests.reel()));
        assertEquals("REEL",item.path("format").asText());assertEquals("video/mp4",item.path("media").get(0).path("contentType").asText());
        mvc.perform(get(item.path("media").get(0).path("url").asText()).with(user(principal(owner)))).andExpect(status().isOk()).andExpect(content().contentType("video/mp4"));
    }
    @Test void anotherUserCannotReadDeleteOrSaveReceivedMedia()throws Exception{
        User owner=person(Role.MARKETING),other=person(Role.MARKETING);var item=receive(owner,photo());String id=item.path("id").asText();
        mvc.perform(get("/api/incoming-media/"+id).with(user(principal(other)))).andExpect(status().isNotFound());
        mvc.perform(get(item.path("media").get(0).path("url").asText()).with(user(principal(other)))).andExpect(status().isNotFound());
        mvc.perform(delete("/api/incoming-media/"+id).with(user(principal(other))).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/api/incoming-media").with(user(principal(other)))).andExpect(jsonPath("$").isEmpty());
        save(other,item,List.of(target(other)),404);
    }
    @Test void normalDraftStillRequiresDestinationsAndDoesNotAutoSubmitOrConfirm()throws Exception{
        User owner=person(Role.MARKETING);var item=receive(owner,photo());int before=publications();save(owner,item,List.of(),400);assertEquals(before,publications());
        JsonNode draft=save(owner,item,List.of(target(owner)),201);
        assertEquals("DRAFT",draft.path("destinations").get(0).path("status").asText());assertEquals("Material recebido",draft.path("title").asText());
        byte[] prepared=mvc.perform(get(item.path("media").get(0).path("url").asText()).with(user(principal(owner)))).andReturn().getResponse().getContentAsByteArray();
        byte[] persisted=mvc.perform(get(draft.path("media").get(0).path("url").asText()).with(user(principal(owner)))).andReturn().getResponse().getContentAsByteArray();assertArrayEquals(prepared,persisted);
        mvc.perform(delete("/api/incoming-media/"+item.path("id").asText()).with(user(principal(owner))).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(draft.path("media").get(0).path("url").asText()).with(user(principal(owner)))).andExpect(status().isOk());
    }
    @Test void accessRevocationImmediatelyBlocksAndNewLoginCannotRecoverOldIntake()throws Exception{
        User owner=person(Role.MARKETING);var old=principal(owner);var item=receive(owner,photo());owner.deactivate();owner=users.saveAndFlush(owner);
        mvc.perform(get("/api/incoming-media/"+item.path("id").asText()).with(user(old))).andExpect(status().isUnauthorized());
        owner.activate();users.saveAndFlush(owner);
        mvc.perform(get("/api/incoming-media/"+item.path("id").asText()).with(user(principal(owner)))).andExpect(status().isNotFound());
    }
    @Test void revocationDuringPreparationLeavesNoPreparedArchive()throws Exception{
        User owner=person(Role.MARKETING);
        org.mockito.Mockito.doAnswer(call->{assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());var result=call.callRealMethod();jdbc.update("UPDATE app_users SET active=false,access_version=access_version+1 WHERE id=?",owner.getId());return result;}).when(images).sanitizeImage(org.mockito.ArgumentMatchers.any());
        mvc.perform(multipart("/api/incoming-media").file(photo()).with(user(principal(owner))).with(csrf())).andExpect(status().isNotFound());
        try(var files=Files.list(temporary)){assertEquals(0,files.count());}
    }
    @Test void revocationDuringPublicationPreparationCannotPersistADraft()throws Exception{
        User owner=person(Role.MARKETING);UUID account=target(person(Role.MANAGEMENT));
        org.mockito.Mockito.doAnswer(call->{
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            var result=call.callRealMethod();jdbc.update("UPDATE app_users SET active=false,access_version=access_version+1 WHERE id=?",owner.getId());return result;
        }).when(images).sanitizeImage(org.mockito.ArgumentMatchers.any());
        var body=Map.of("title","Concurrent revocation","caption","Synthetic","format","POST","destinations",List.of(Map.of("accountId",account,"requestApproval",false)));
        mvc.perform(multipart("/api/publications").file(photo()).file(new MockMultipartFile("data","data.json","application/json",json.writeValueAsBytes(body)))
                .with(user(principal(owner))).with(csrf())).andExpect(status().isForbidden());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM publications WHERE creator_id=?",Integer.class,owner.getId()));
    }
    @Test void expiredAndCorruptMetadataAreUnavailable()throws Exception{
        User owner=person(Role.MARKETING);var item=receive(owner,photo());Path path=temporary.resolve(item.path("id").asText()+".zip");
        try(var zip=new ZipFile(path.toFile())){var stored=json.readTree(zip.getInputStream(zip.getEntry("bundle.json")).readAllBytes());var changed=(tools.jackson.databind.node.ObjectNode)stored;changed.put("expiresAt",0);byte[] data=json.writeValueAsBytes(changed);zip.close();try(var out=new ZipOutputStream(Files.newOutputStream(path))){out.putNextEntry(new ZipEntry("bundle.json"));out.write(data);out.closeEntry();}}
        mvc.perform(get("/api/incoming-media/"+item.path("id").asText()).with(user(principal(owner)))).andExpect(status().isNotFound());assertFalse(Files.exists(path));
        var damaged=receive(owner,photo());Files.writeString(temporary.resolve(damaged.path("id").asText()+".zip"),"not a zip");
        mvc.perform(get("/api/incoming-media/"+damaged.path("id").asText()).with(user(principal(owner)))).andExpect(status().isNotFound());
    }
    @Test void ownerQuotaCanBeReleasedByDiscardingAndInvalidMediaLeavesNoArchive()throws Exception{
        User owner=person(Role.MARKETING);var first=receive(owner,photo());receive(owner,photo());receive(owner,photo());
        mvc.perform(multipart("/api/incoming-media").file(photo()).with(user(principal(owner))).with(csrf())).andExpect(status().isInsufficientStorage());
        mvc.perform(delete("/api/incoming-media/"+first.path("id").asText()).with(user(principal(owner))).with(csrf())).andExpect(status().isNoContent());receive(owner,photo());
        clear();mvc.perform(multipart("/api/incoming-media").file(new MockMultipartFile("files","spoof.mp4","video/mp4","#EXTM3U https://example.invalid".getBytes())).with(user(principal(owner))).with(csrf())).andExpect(status().isBadRequest());
        try(var files=Files.list(temporary)){assertEquals(0,files.count());}
    }
    @Test void mixedVideoAndPhotosAreRejected()throws Exception{
        User owner=person(Role.MARKETING);mvc.perform(multipart("/api/incoming-media").file(photo()).file(new MockMultipartFile("files","clip.mov","video/quicktime",PublicationWorkflowIntegrationTests.reel())).with(user(principal(owner))).with(csrf())).andExpect(status().isBadRequest());
    }
    @Test void pwaResourcesArePublicButDoNotExemptAnonymousPost()throws Exception{
        mvc.perform(get("/manifest.webmanifest")).andExpect(status().isOk());mvc.perform(get("/share-worker.js")).andExpect(status().isOk());
        mvc.perform(multipart("/api/incoming-media").file(photo()).with(csrf())).andExpect(status().isUnauthorized());
    }
    UUID target(User owner){Course course=courses.saveAndFlush(new Course("Curso "+UUID.randomUUID()));return accounts.saveAndFlush(new InstagramAccount(InstagramAccountType.COURSE,course,"s_"+UUID.randomUUID().toString().replace("-",""),"Perfil",owner)).getId();}
    JsonNode save(User owner,JsonNode incoming,List<UUID> targets,int expected)throws Exception{
        var body=Map.of("title",incoming.path("title").asText(),"caption",incoming.path("text").asText(),"format",incoming.path("format").asText(),"destinations",targets.stream().map(id->Map.of("accountId",id,"requestApproval",false)).toList(),"mediaOrder",List.of("incoming:"+incoming.path("id").asText()+":"+incoming.path("media").get(0).path("id").asText()));
        var result=mvc.perform(multipart("/api/publications").file(new MockMultipartFile("data","data.json","application/json",json.writeValueAsBytes(body))).with(user(principal(owner))).with(csrf())).andExpect(status().is(expected)).andReturn();return expected<300?json.readTree(result.getResponse().getContentAsString()):null;
    }
}
