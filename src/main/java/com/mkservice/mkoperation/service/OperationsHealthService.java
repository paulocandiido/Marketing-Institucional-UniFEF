package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.security.CurrentActor;
import java.nio.file.*;
import java.time.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class OperationsHealthService {
    private final CurrentActor actor;private final StorageCapacityService storage;private final JdbcTemplate jdbc;private final Path status;private final SchedulerHealthService scheduler;
    public OperationsHealthService(CurrentActor actor,StorageCapacityService storage,JdbcTemplate jdbc,
            @Value("${mkoperation.maintenance.status-file:.local/maintenance/demo/status.json}")String file,SchedulerHealthService scheduler){this.actor=actor;this.storage=storage;this.jdbc=jdbc;this.scheduler=scheduler;status=Path.of(file).toAbsolutePath().normalize();}
    public record Backup(String state,String message,Instant lastSuccess) { }
    public record Health(StorageCapacityService.Usage storage,Backup backup,java.util.List<SchedulerHealthService.Worker> workers) { }
    public Health health(){actor.requireManagement();return new Health(storage.usage(),backup(),scheduler.snapshot());}
    private Backup backup(){
        if(!Files.isRegularFile(status)||Files.isSymbolicLink(status))return new Backup("NOT_CONFIGURED","Nenhum backup automático registrado para este ambiente",null);
        try{
            if(Files.size(status)>16384)throw new IllegalArgumentException();
            String content=Files.readString(status);if(content.startsWith("\uFEFF"))content=content.substring(1);
            var node=JsonMapper.builder().build().readTree(content);
            String database=jdbc.queryForObject("SELECT current_database()",String.class);
            if(!database.equals(node.path("databaseName").asString()))return new Backup("NOT_CONFIGURED","Nenhum backup automático registrado para este ambiente",null);
            Instant success=node.path("lastSuccess").isTextual()?Instant.parse(node.path("lastSuccess").asString()):null;
            if(!"OK".equals(node.path("state").asString()))return new Backup("FAILED","A última tentativa falhou; confira a manutenção",success);
            if(success==null||success.isBefore(Instant.now().minus(Duration.ofHours(26))))return new Backup("STALE","O backup está atrasado",success);
            return new Backup("OK","Backup recente concluído",success);
        }catch(Exception ex){return new Backup("UNAVAILABLE","Não foi possível conferir o backup",null);}
    }
}
