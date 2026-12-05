package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.AccessPrincipal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class AuditQueryIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    private final JsonMapper json=JsonMapper.builder().build();
    private static final Instant TIME=Instant.parse("2026-01-15T15:00:00Z");

    @Test void onlyManagementCanReadEvenWithForgedRoleParameters() throws Exception {
        mvc.perform(get("/api/audit")).andExpect(status().isUnauthorized());
        for(Role role:List.of(Role.MARKETING,Role.COORDINATION)){
            User actor=person(role);
            if(role==Role.MARKETING){actor.changePublishingPermissions(true,true);users.saveAndFlush(actor);}
            mvc.perform(get("/api/audit?role=MANAGEMENT&category=ALL").with(user(new AccessPrincipal(actor,false))))
                    .andExpect(status().isForbidden());
        }
    }
    @Test void projectsHumanLabelsWithoutRawDetailsOrCredentialsAndNeverMutatesHistory() throws Exception {
        User manager=person(Role.MANAGEMENT);
        row(manager.getId(),"USER_STATUS_CHANGED","USER",manager.getId(),"active=false",TIME);
        row(manager.getId(),"USER_CREATED","USER",manager.getId(),"synthetic-private-marker",TIME.minusSeconds(1));
        long before=jdbc.queryForObject("SELECT count(*) FROM audit_logs",Long.class);
        MvcResult result=query(manager,"&category=ACCESS&size=10");
        JsonNode body=tree(result);
        assertEquals(2,body.path("content").size());
        assertEquals("Acesso revogado",body.path("content").get(0).path("actionLabel").asString());
        assertEquals(manager.getName(),body.path("content").get(0).path("actorName").asString());
        assertEquals("Usuário: "+manager.getName(),body.path("content").get(0).path("resourceLabel").asString());
        String response=result.getResponse().getContentAsString();
        for(String hidden:List.of("details","password","synthetic-private-marker",manager.getEmail(),manager.getPasswordHash()))assertFalse(response.contains(hidden));
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM audit_logs",Long.class));
        mvc.perform(delete("/api/audit").with(csrf()).with(user(new AccessPrincipal(manager,false))))
                .andExpect(status().isMethodNotAllowed());
    }
    @Test void filtersByCategoryAndActorBeforePagination() throws Exception {
        User manager=person(Role.MANAGEMENT),other=person(Role.MANAGEMENT);
        for(int i=0;i<3;i++)row(manager.getId(),"PUBLICATION_CREATED","PUBLICATION",UUID.randomUUID(),"fixture",TIME.plusSeconds(i));
        row(manager.getId(),"USER_CREATED","USER",manager.getId(),"fixture",TIME.minusSeconds(10));
        row(other.getId(),"USER_CREATED","USER",other.getId(),"fixture",TIME);
        JsonNode result=tree(query(manager,"&category=ACCESS&size=1"));
        assertEquals(1,result.path("content").size());assertFalse(result.path("hasNext").asBoolean());
        assertEquals("Pessoa cadastrada",result.path("content").get(0).path("actionLabel").asString());
    }
    @Test void paginationUsesStableTieBreakAndDoesNotRepeatRows() throws Exception {
        User manager=person(Role.MANAGEMENT);
        for(int i=0;i<5;i++)row(manager.getId(),"USER_CREATED","USER",manager.getId(),"fixture",TIME);
        HashSet<String> seen=new HashSet<>();
        for(int page=0;page<3;page++){
            JsonNode result=tree(query(manager,"&size=2&page="+page));
            assertEquals(page<2,result.path("hasNext").asBoolean());
            for(JsonNode item:result.path("content"))assertTrue(seen.add(item.path("id").asString()));
        }
        assertEquals(5,seen.size());
    }
    @Test void inclusiveDatesUseSaoPauloMidnightRatherThanUtc() throws Exception {
        User manager=person(Role.MANAGEMENT);
        Instant start=Instant.parse("2026-01-15T03:00:00Z"),end=start.plusSeconds(86400);
        UUID included=row(manager.getId(),"USER_CREATED","USER",manager.getId(),"fixture",start);
        row(manager.getId(),"USER_CREATED","USER",manager.getId(),"fixture",start.minusNanos(1000000));
        row(manager.getId(),"USER_CREATED","USER",manager.getId(),"fixture",end);
        JsonNode content=tree(query(manager,"")).path("content");
        assertEquals(1,content.size());assertEquals(included.toString(),content.get(0).path("id").asString());
    }
    @Test void authorizationIsDistinctFromConfirmedPublicationIncludingLegacyEvents() throws Exception {
        User manager=person(Role.MANAGEMENT);
        row(manager.getId(),"REAL_PUBLICATION_CONFIRMED","PUBLICATION",UUID.randomUUID(),"revision=1;mode=REAL;destinations=2",TIME);
        row(manager.getId(),"REAL_PUBLICATION_AUTHORIZED","PUBLICATION",UUID.randomUUID(),"fixture",TIME.plusSeconds(1));
        row(manager.getId(),"REAL_PUBLICATION_CONFIRMED","PUBLICATION",UUID.randomUUID(),"destination=fixture;mode=REAL;revision=1",TIME.plusSeconds(2));
        JsonNode content=tree(query(manager,"")).path("content");
        assertEquals("Destino publicado no Instagram",content.get(0).path("actionLabel").asString());
        assertEquals("Envio real autorizado",content.get(1).path("actionLabel").asString());
        assertEquals("Envio real autorizado",content.get(2).path("actionLabel").asString());
    }
    @Test void deletedActorAndSystemEventsHaveSafeFallbacks() throws Exception {
        User manager=person(Role.MANAGEMENT);UUID missing=UUID.randomUUID();
        row(missing,"<script>unknown</script>","PUBLICATION",UUID.randomUUID(),"fixture",TIME);
        row(null,"INITIAL_MANAGEMENT_CREATED","USER",manager.getId(),"fixture",TIME);
        JsonNode unknown=tree(mvc.perform(get("/api/audit?from=2026-01-15&to=2026-01-15&actorId="+missing)
                .with(user(new AccessPrincipal(manager,false)))).andExpect(status().isOk()).andReturn()).path("content").get(0);
        assertEquals("Pessoa indisponível",unknown.path("actorName").asString());
        assertEquals("Atividade registrada",unknown.path("actionLabel").asString());
        assertEquals("Publicação: Conteúdo indisponível",unknown.path("resourceLabel").asString());
        JsonNode all=tree(mvc.perform(get("/api/audit?from=2026-01-15&to=2026-01-15&size=50")
                .with(user(new AccessPrincipal(manager,false)))).andExpect(status().isOk()).andReturn()).path("content");
        boolean system=false;for(JsonNode item:all)if(item.path("actorName").asString().equals("Sistema"))system=true;
        assertTrue(system);
    }
    @Test void rejectsMalformedUnboundedAndExtremeQueries() throws Exception {
        User manager=person(Role.MANAGEMENT);
        for(String query:List.of("from=2026-02-01&to=2026-01-01","from=2020-01-01&to=2026-01-01","page=-1","page=10001","size=0","size=51","category=UNKNOWN","actorId=invalid","from=invalid","to=%2B999999999-12-31")){
            mvc.perform(get("/api/audit?"+query).with(user(new AccessPrincipal(manager,false)))).andExpect(status().isBadRequest());
        }
        JsonNode defaults=tree(mvc.perform(get("/api/audit").with(user(new AccessPrincipal(manager,false))))
                .andExpect(status().isOk()).andReturn());
        LocalDate today=LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        assertEquals(today.toString(),defaults.path("to").asString());assertEquals(today.minusDays(29).toString(),defaults.path("from").asString());
    }
    @Test void revokingLoggedInManagementImmediatelyBlocksAudit() throws Exception {
        String password=UUID.randomUUID().toString();String key="audit_"+UUID.randomUUID().toString().replace("-","");
        User manager=users.saveAndFlush(new User("Direção de teste",key,key+"@example.test",Role.MANAGEMENT,encoder.encode(password)));
        MvcResult logged=mvc.perform(post("/api/auth/login").with(csrf()).param("username",key).param("password",password))
                .andExpect(status().isNoContent()).andReturn();
        MockHttpSession session=(MockHttpSession)logged.getRequest().getSession(false);assertNotNull(session);
        mvc.perform(get("/api/audit").session(session)).andExpect(status().isOk());
        manager.deactivate();users.saveAndFlush(manager);
        mvc.perform(get("/api/audit").session(session)).andExpect(status().isUnauthorized());assertTrue(session.isInvalid());
    }
    @Test void loginReferenceDoesNotRepeatTheActorAndResourcesHaveExplicitTypes() throws Exception {
        User manager=person(Role.MANAGEMENT);
        row(manager.getId(),"LOGIN_SUCCEEDED","USER",manager.getId(),"fixture",TIME.plusSeconds(3));
        row(manager.getId(),"USER_CREATED","USER",manager.getId(),"fixture",TIME.plusSeconds(2));
        row(manager.getId(),"COURSE_CREATED","COURSE",UUID.randomUUID(),"fixture",TIME.plusSeconds(1));
        row(manager.getId(),"INSTAGRAM_CONNECTED","INSTAGRAM_ACCOUNT",UUID.randomUUID(),"fixture",TIME);
        JsonNode rows=tree(query(manager,"")).path("content");
        assertEquals("Acesso ao UniFEF Comunica",rows.get(0).path("resourceLabel").asString());
        assertEquals("Usuário: "+manager.getName(),rows.get(1).path("resourceLabel").asString());
        assertEquals("Curso: Curso indisponível",rows.get(2).path("resourceLabel").asString());
        assertEquals("Instagram: Perfil indisponível",rows.get(3).path("resourceLabel").asString());
    }
    @Test
    @org.springframework.transaction.annotation.Transactional
    void destinationReferenceUsesTheReviewedProfileAndNeverCrossesPublicationBoundaries() throws Exception {
        User manager=person(Role.MANAGEMENT);UUID publication=UUID.randomUUID(),course=UUID.randomUUID(),account=UUID.randomUUID(),destination=UUID.randomUUID();
        jdbc.update("INSERT INTO courses(id,name,active,created_at,version) VALUES(?,?,true,?,0)",course,"Curso de teste",Timestamp.from(TIME));
        String handle="audit."+UUID.randomUUID().toString().replace("-","");
        jdbc.update("INSERT INTO instagram_accounts(id,account_type,course_id,username,display_name,active,registered_by,created_at,version) VALUES(?,'COURSE',?,?,?,true,?,?,0)",account,course,handle,"Perfil de teste",manager.getId(),Timestamp.from(TIME));
        jdbc.update("INSERT INTO publications(id,title,format,caption,creator_id,origin_role,content_revision,created_at) VALUES(?,?,'POST','',?,'MARKETING',1,?)",publication,"Volta às aulas",manager.getId(),Timestamp.from(TIME));
        jdbc.update("INSERT INTO publication_destinations(id,publication_id,account_id,account_username,content_revision,caption,fingerprint,required_approver,approval,status) VALUES(?,?,?,?,1,'',?,'NONE','NOT_REQUIRED','READY')",destination,publication,account,"perfil.revisado","f".repeat(64));
        row(manager.getId(),"DESTINATION_SIMULATION_ATTEMPTED","PUBLICATION",publication,"destination="+destination+";revision=1;private-marker",TIME.plusSeconds(3));
        row(manager.getId(),"SIMULATION_CONFIRMED","PUBLICATION",publication,"revision=1;destinations=1;private-marker",TIME.plusSeconds(2));
        row(manager.getId(),"DESTINATION_SIMULATION_ATTEMPTED","PUBLICATION",UUID.randomUUID(),"destination="+destination, TIME.plusSeconds(1));
        row(manager.getId(),"DESTINATION_SIMULATION_ATTEMPTED","PUBLICATION",publication,"destination=malformed-private-marker",TIME);
        MvcResult result=query(manager,"");JsonNode rows=tree(result).path("content");
        assertEquals("Publicação: Volta às aulas · @perfil.revisado",rows.get(0).path("resourceLabel").asString());
        assertEquals("Publicação: Volta às aulas",rows.get(1).path("resourceLabel").asString());
        assertEquals("Publicação: Conteúdo indisponível",rows.get(2).path("resourceLabel").asString());
        assertEquals("Publicação: Volta às aulas",rows.get(3).path("resourceLabel").asString());
        assertFalse(result.getResponse().getContentAsString().contains("private-marker"));
        assertFalse(result.getResponse().getContentAsString().contains(handle));
    }
    private User person(Role role){
        String key="audit_"+UUID.randomUUID().toString().replace("-","");
        return users.saveAndFlush(new User("Pessoa de teste",key,key+"@example.test",role,"unused-synthetic-hash"));
    }
    private UUID row(UUID actor,String action,String type,UUID resource,String details,Instant at){
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO audit_logs(id,actor_id,action,resource_type,resource_id,details,created_at) VALUES(?,?,?,?,?,?,?)",id,actor,action,type,resource,details,Timestamp.from(at));return id;
    }
    private MvcResult query(User manager,String extra) throws Exception {
        return mvc.perform(get("/api/audit?from=2026-01-15&to=2026-01-15&actorId="+manager.getId()+extra)
                .with(user(new AccessPrincipal(manager,false)))).andExpect(status().isOk()).andReturn();
    }
    private JsonNode tree(MvcResult result) throws Exception {return json.readTree(result.getResponse().getContentAsString());}
}
