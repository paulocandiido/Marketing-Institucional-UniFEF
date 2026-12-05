package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.dto.CreateUserRequest;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.PasswordPolicy;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-demo")
public class LocalSetupController {
    private final UserRepository users;private final CourseRepository courses;private final InstagramAccountRepository accounts;
    private final AuditLogRepository audit;private final PasswordEncoder encoder;private final JdbcTemplate jdbc;
    public LocalSetupController(UserRepository users,CourseRepository courses,InstagramAccountRepository accounts,AuditLogRepository audit,PasswordEncoder encoder,JdbcTemplate jdbc){this.users=users;this.courses=courses;this.accounts=accounts;this.audit=audit;this.encoder=encoder;this.jdbc=jdbc;}
    @PostMapping("/api/local-setup") @ResponseStatus(HttpStatus.CREATED) @Transactional
    public void setup(@Valid @RequestBody CreateUserRequest request){
        jdbc.execute("SELECT pg_advisory_xact_lock(7913372401)");
        if(users.count()!=0){throw new ResponseStatusException(HttpStatus.CONFLICT,"O primeiro acesso já foi configurado.");}
        PasswordPolicy.validate(request.getPassword(), true);
        User owner=users.saveAndFlush(new User(request.getName(),request.getUsername(),request.getEmail(),Role.MANAGEMENT,encoder.encode(request.getPassword())));
        audit.save(new AuditLog(owner.getId(),"LOCAL_DEMO_INITIALIZED","USER",owner.getId(),"Ambiente local isolado; cadastro explícito do primeiro acesso."));
        if(courses.count()==0&&accounts.count()==0){
            String[][] examples={{"Administração — exemplo","demo_administracao"},{"Enfermagem — exemplo","demo_enfermagem"},{"Sistemas de Informação — exemplo","demo_sistemas"},{"Direito — exemplo","demo_direito"}};
            for(String[] entry:examples){Course course=courses.saveAndFlush(new Course(entry[0]));accounts.save(new InstagramAccount(InstagramAccountType.COURSE,course,entry[1],entry[0],owner));}
            accounts.save(new InstagramAccount(InstagramAccountType.INSTITUTIONAL,null,"demo_fef","FEF Institucional — exemplo",owner));
        }
    }
}
