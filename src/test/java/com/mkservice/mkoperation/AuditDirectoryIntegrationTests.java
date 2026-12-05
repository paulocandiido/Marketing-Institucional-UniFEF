package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.dto.UserDirectoryView;
import com.mkservice.mkoperation.repository.AuditQueryStore;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.AccessPrincipal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties="mkoperation.directory.technical-usernames=activity.technical,activity.revoked,activity.marketing")
@ActiveProfiles("test")
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class AuditDirectoryIntegrationTests {
    private static final Instant TIME=Instant.parse("2026-02-20T15:00:00Z");
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    private final JsonMapper json=JsonMapper.builder().build();

    @Test void activityOmitsTechnicalActorsAndTargetsButPreservesTheCompleteAudit() throws Exception {
        User manager=person(Role.MANAGEMENT,null),technical=person(Role.MANAGEMENT,"activity.technical");
        UUID authored=row(technical,"USER_CREATED","USER",manager.getId(),0);
        UUID targeted=row(manager,"USER_STATUS_CHANGED","USER",technical.getId(),1);
        UUID ordinary=row(manager,"COURSE_CREATED","COURSE",UUID.randomUUID(),2);
        UUID system=row(null,"COURSE_CREATED","COURSE",UUID.randomUUID(),3);
        long before=jdbc.queryForObject("SELECT count(*) FROM audit_logs",Long.class);

        JsonNode team=query(manager,"");
        assertEquals(Set.of(ordinary.toString(),system.toString()),ids(team));
        assertFalse(team.toString().contains(technical.getName()));
        assertEquals(ids(team),ids(query(manager,"&directory=TEAM")));
        assertEquals(ids(team),ids(query(technical,"")));
        assertTrue(ids(query(manager,"&actorId="+technical.getId())).isEmpty());
        assertEquals(Set.of(ordinary.toString()),ids(query(manager,"&actorId="+manager.getId())));
        assertTrue(ids(query(manager,"&category=ACCESS")).isEmpty());
        assertEquals(Set.of(authored.toString(),targeted.toString()),ids(query(manager,"&directory=TECHNICAL")));
        assertEquals(Set.of(authored.toString(),targeted.toString(),ordinary.toString(),system.toString()),ids(query(manager,"&directory=ALL")));
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM audit_logs",Long.class));
        assertEquals(technical.getPasswordHash(),users.findById(technical.getId()).orElseThrow().getPasswordHash());
    }

    @Test void technicalEntriesAreExcludedBeforePaginationEvenWhenRevoked() throws Exception {
        User manager=person(Role.MANAGEMENT,null),technical=person(Role.MANAGEMENT,"activity.revoked");
        technical.deactivate();users.saveAndFlush(technical);
        for(int i=0;i<9;i++)row(technical,"LOGIN_SUCCEEDED","USER",technical.getId(),i);
        Set<String> expected=new HashSet<>();
        for(int i=0;i<3;i++)expected.add(row(manager,"USER_CREATED","USER",manager.getId(),i*3).toString());
        Set<String> found=new HashSet<>();
        for(int page=0;page<3;page++){
            JsonNode result=query(manager,"&category=ACCESS&size=1&page="+page);
            assertEquals(1,result.path("content").size());
            assertEquals(page<2,result.path("hasNext").asBoolean());
            assertTrue(found.add(result.path("content").get(0).path("id").asString()));
        }
        assertEquals(expected,found);
        assertTrue(ids(query(manager,"&size=1&page=3")).isEmpty());
    }

    @Test void directoryConfigurationDoesNotHideAnInstitutionMarketingAccount() throws Exception {
        User manager=person(Role.MANAGEMENT,null),marketing=person(Role.MARKETING,"activity.marketing");
        UUID event=row(marketing,"LOGIN_SUCCEEDED","USER",marketing.getId(),0);
        assertEquals(Set.of(event.toString()),ids(query(manager,"&actorId="+marketing.getId())));
        assertTrue(ids(query(manager,"&directory=TECHNICAL")).isEmpty());
        assertEquals(Role.MARKETING,users.findById(marketing.getId()).orElseThrow().getRole());
    }

    @Test void allAuditViewsRequireActiveManagementAndRejectInvalidViews() throws Exception {
        for(String view:List.of("TEAM","TECHNICAL","ALL")){
            mvc.perform(get("/api/audit").param("directory",view)).andExpect(status().isUnauthorized());
            for(Role role:List.of(Role.MARKETING,Role.COORDINATION)){
                User person=person(role,null);
                mvc.perform(get("/api/audit").param("directory",view).with(user(new AccessPrincipal(person,false))))
                        .andExpect(status().isForbidden());
            }
        }
        User revoked=person(Role.MANAGEMENT,null);revoked.deactivate();users.saveAndFlush(revoked);
        mvc.perform(get("/api/audit?directory=ALL").with(user(new AccessPrincipal(revoked,false))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/audit?directory=invalid").with(user(new AccessPrincipal(person(Role.MANAGEMENT,null),false))))
                .andExpect(status().isBadRequest());
    }

    @Test void emptyTechnicalConfigurationKeepsTheWholeTeamWithoutInventingTechnicalUsers(){
        User manager=person(Role.MANAGEMENT,"activity.technical");
        UUID event=row(manager,"LOGIN_SUCCEEDED","USER",manager.getId(),0);
        AuditQueryStore store=new AuditQueryStore(jdbc,new MockEnvironment().withProperty("mkoperation.directory.technical-usernames",""));
        Instant start=TIME.minusSeconds(1),end=TIME.plusSeconds(1);
        assertEquals(List.of(event),store.find(start,end,null,null,UserDirectoryView.TEAM,0,20).stream().map(AuditQueryStore.Row::id).toList());
        assertTrue(store.find(start,end,null,null,UserDirectoryView.TECHNICAL,0,20).isEmpty());
        assertEquals(List.of(event),store.find(start,end,null,null,UserDirectoryView.ALL,0,20).stream().map(AuditQueryStore.Row::id).toList());
    }

    private User person(Role role,String username){
        String random=UUID.randomUUID().toString();
        return users.saveAndFlush(new User("Synthetic "+random,username==null?random:username,
                random+"@example.invalid",role,"unused-synthetic-hash"));
    }
    private UUID row(User actor,String action,String type,UUID resource,int seconds){
        UUID id=UUID.randomUUID();
        jdbc.update("INSERT INTO audit_logs(id,actor_id,action,resource_type,resource_id,details,created_at) VALUES(?,?,?,?,?,?,?)",
                id,actor==null?null:actor.getId(),action,type,resource,"synthetic-fixture",Timestamp.from(TIME.plusSeconds(seconds)));
        return id;
    }
    private JsonNode query(User manager,String parameters) throws Exception {
        var result=mvc.perform(get("/api/audit?from=2026-02-20&to=2026-02-20"+parameters)
                .with(user(new AccessPrincipal(manager,false)))).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
    private Set<String> ids(JsonNode page){
        Set<String> result=new HashSet<>();
        for(JsonNode entry:page.path("content"))assertTrue(result.add(entry.path("id").asString()));
        return result;
    }
}
