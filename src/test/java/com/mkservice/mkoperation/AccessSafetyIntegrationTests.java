package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.AccessPrincipal;
import com.mkservice.mkoperation.service.AccessService;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class AccessSafetyIntegrationTests {
    @Autowired UserRepository users;@Autowired AccessService access;@Autowired JdbcTemplate jdbc;@Autowired PasswordEncoder encoder;
    private List<UUID> previous;private final List<User> created=new ArrayList<>();
    @BeforeEach void isolateAdministrators(){
        previous=jdbc.query("SELECT id FROM app_users WHERE role='MANAGEMENT' AND active",(r,n)->r.getObject(1,UUID.class));
        jdbc.update("UPDATE app_users SET active=false WHERE role='MANAGEMENT' AND active");
    }
    @AfterEach void restoreSyntheticFixtures(){
        SecurityContextHolder.clearContext();
        for(User user:created)jdbc.update("UPDATE app_users SET active=false WHERE id=?",user.getId());
        for(UUID id:previous)jdbc.update("UPDATE app_users SET active=true WHERE id=?",id);
    }
    private User manager(){String id=UUID.randomUUID().toString();User user=users.saveAndFlush(new User("Synthetic manager",id,id+"@example.invalid",Role.MANAGEMENT,encoder.encode(UUID.randomUUID().toString())));created.add(user);return user;}
    private void act(User user){var principal=new AccessPrincipal(user,true);SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,principal.getAuthorities()));}
    @Test void pendingInvitationDoesNotAllowTheLastActiveManagerToBeDisabled(){
        User active=manager(),pending=manager();pending.requireInitialActivation();users.saveAndFlush(pending);act(active);
        ResponseStatusException error=assertThrows(ResponseStatusException.class,()->access.changeUserStatus(active.getId(),false));
        assertEquals(409,error.getStatusCode().value());assertTrue(users.findById(active.getId()).orElseThrow().hasSystemAccess());
    }
    @Test void simultaneousSelfDeactivationsLeaveOneAdministrator()throws Exception{
        User first=manager(),second=manager();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            List<Future<Integer>> work=new ArrayList<>();for(User user:List.of(first,second))work.add(pool.submit(()->{
                start.await();act(user);try{access.changeUserStatus(user.getId(),false);return 200;}
                catch(ResponseStatusException error){return error.getStatusCode().value();}finally{SecurityContextHolder.clearContext();}
            }));
            start.countDown();var results=new ArrayList<Integer>();for(var future:work)results.add(future.get(15,TimeUnit.SECONDS));
            Collections.sort(results);assertEquals(List.of(200,409),results);
            assertEquals(1,users.countByRoleAndActiveTrueAndActivationPendingFalse(Role.MANAGEMENT));
        }finally{pool.shutdownNow();}
    }
}
