package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.repository.UserRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="mkoperation.directory.technical-usernames=paulo.candido,technical.revoked,technical.marketing")
@ActiveProfiles("test")
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class UserDirectoryIntegrationTests {
    private static final AtomicInteger CLIENT=new AtomicInteger();
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    private final JsonMapper json=JsonMapper.builder().build();

    @Test void technicalOwnerLogsInIsAbsentFromTeamButRemainsManageableAndAudited() throws Exception {
        Account owner=account(Role.MANAGEMENT,"paulo.candido");
        MockHttpSession ownerSession=login(owner);
        Account manager=account(Role.MANAGEMENT,null);
        MockHttpSession management=login(manager);
        mvc.perform(get("/api/me").session(ownerSession)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("paulo.candido"))
                .andExpect(jsonPath("$.role").value("MANAGEMENT"))
                .andExpect(jsonPath("$.active").value(true));
        JsonNode common=directory(management,"",100,0);
        assertFalse(common.path("content").toString().contains(owner.user().getId().toString()));
        JsonNode technical=directory(management,"TECHNICAL",100,0);
        assertTrue(technical.path("content").toString().contains(owner.user().getId().toString()));
        assertTrue(directory(management,"ALL",100,0).path("content").toString().contains(owner.user().getId().toString()));
        mvc.perform(get("/api/audit").session(management).param("actorId",owner.user().getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(get("/api/audit").session(management).param("actorId",owner.user().getId().toString()).param("directory","ALL"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].actionLabel").value("Entrou no sistema"))
                .andExpect(jsonPath("$.content[0].actorName").value(owner.user().getName()));
        User unchanged=users.findById(owner.user().getId()).orElseThrow();
        assertEquals(owner.user().getPasswordHash(),unchanged.getPasswordHash());
        assertEquals(0,unchanged.getAccessVersion());
        assertTrue(unchanged.isActive());
        assertFalse(technical.toString().contains(unchanged.getPasswordHash()));
        assertFalse(technical.toString().contains(owner.password()));
    }

    @Test void filteringHappensBeforePaginationAndTotalCounts() throws Exception {
        MockHttpSession manager=login(account(Role.MANAGEMENT,null));
        long expected=jdbc.queryForObject("SELECT count(*) FROM access_test.app_users WHERE NOT (role='MANAGEMENT' AND username IN ('paulo.candido','technical.revoked','technical.marketing'))",Long.class);
        Set<String> collected=new HashSet<>();
        for(int page=0;page<expected;page++){
            JsonNode result=directory(manager,"TEAM",1,page);
            assertEquals(expected,result.path("totalElements").asLong());
            assertEquals(1,result.path("content").size());
            JsonNode person=result.path("content").get(0);
            assertTrue(collected.add(person.path("id").asString()));
            if(person.path("role").asString().equals("MANAGEMENT"))
                assertFalse(List.of("paulo.candido","technical.revoked","technical.marketing").contains(person.path("username").asString()));
        }
        assertEquals(expected,collected.size());
    }

    @Test void everyDirectoryViewStillRequiresActiveManagement() throws Exception {
        for(String view:List.of("TEAM","TECHNICAL","ALL"))
            mvc.perform(get("/api/users").param("directory",view)).andExpect(status().isUnauthorized());
        for(Role role:List.of(Role.MARKETING,Role.COORDINATION)){
            MockHttpSession session=login(account(role,null));
            for(String view:List.of("TEAM","TECHNICAL","ALL"))
                mvc.perform(get("/api/users").session(session).param("directory",view)).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/users").session(login(account(Role.MANAGEMENT,null))).param("directory","invalid"))
                .andExpect(status().isBadRequest());
    }

    @Test void technicalAccountStillRequiresItsPasswordAndRevocationEndsExistingAccess() throws Exception {
        Account technical=account(Role.MANAGEMENT,"technical.revoked");
        MockHttpSession session=login(technical),manager=login(account(Role.MANAGEMENT,null));
        authenticate(technical,UUID.randomUUID().toString()).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/users/{id}/status",technical.user().getId()).session(manager).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
        authenticate(technical,technical.password()).andExpect(status().isUnauthorized());
        assertEquals(technical.user().getPasswordHash(),users.findById(technical.user().getId()).orElseThrow().getPasswordHash());
        assertTrue(directory(manager,"TECHNICAL",100,0).path("content").toString().contains(technical.user().getId().toString()));
    }

    @Test void directoryConfigurationCannotPromoteMarketingToAnAdministrator() throws Exception {
        Account marketing=account(Role.MARKETING,"technical.marketing");
        MockHttpSession manager=login(account(Role.MANAGEMENT,null));
        assertTrue(directory(manager,"TEAM",100,0).path("content").toString().contains(marketing.user().getId().toString()));
        assertFalse(directory(manager,"TECHNICAL",100,0).path("content").toString().contains(marketing.user().getId().toString()));
        mvc.perform(get("/api/me").session(login(marketing))).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MARKETING"))
                .andExpect(jsonPath("$.canPublish").value(false));
    }

    private JsonNode directory(MockHttpSession session,String view,int size,int page) throws Exception {
        var request=get("/api/users").session(session).param("size",String.valueOf(size)).param("page",String.valueOf(page)).param("sort","id,asc");
        if(!view.isEmpty())request.param("directory",view);
        MvcResult result=mvc.perform(request).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
    private Account account(Role role,String username){
        String random=UUID.randomUUID().toString();
        String password=UUID.randomUUID().toString();
        User user=users.saveAndFlush(new User("Synthetic "+random,username==null?random:username,
                random+"@example.invalid",role,encoder.encode(password)));
        return new Account(user,password);
    }
    private org.springframework.test.web.servlet.ResultActions authenticate(Account account,String password) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf()).with(request->{
            int sequence=CLIENT.incrementAndGet();request.setRemoteAddr("198.51."+(sequence/250)+"."+(sequence%250+1));return request;
        }).param("username",account.user().getUsername()).param("password",password));
    }
    private MockHttpSession login(Account account) throws Exception {
        MvcResult result=authenticate(account,account.password()).andExpect(status().isNoContent()).andReturn();
        MockHttpSession session=(MockHttpSession)result.getRequest().getSession(false);assertNotNull(session);return session;
    }
    private record Account(User user,String password){}
}
