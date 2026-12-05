package com.mkservice.mkoperation.service;

import java.time.*;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SchedulerHealthService {
    private final JdbcTemplate jdbc;private final boolean simulation,realWorker;private final RealPublishingSettings real;
    public SchedulerHealthService(JdbcTemplate jdbc,@Value("${mkoperation.scheduler.enabled:false}")boolean simulation,@Value("${mkoperation.real-publishing.worker-enabled:true}")boolean realWorker,RealPublishingSettings real){this.jdbc=jdbc;this.simulation=simulation;this.real=real;this.realWorker=realWorker;}
    public record Worker(String name,String state,Instant lastSuccess,int failures,long overdue) { }
    public void completed(String name,int failures){jdbc.update("INSERT INTO worker_heartbeats(name,last_attempt,last_success,failures) VALUES(?,CURRENT_TIMESTAMP,CASE WHEN ?=0 THEN CURRENT_TIMESTAMP END,?) ON CONFLICT(name) DO UPDATE SET last_attempt=CURRENT_TIMESTAMP,last_success=CASE WHEN EXCLUDED.failures=0 THEN CURRENT_TIMESTAMP ELSE worker_heartbeats.last_success END,failures=EXCLUDED.failures",name,failures,failures);}
    public List<Worker> snapshot(){return List.of(worker("SIMULATION",simulation),worker("REAL",realWorker&&real.enabled()&&real.schedulingEnabled()));}
    private Worker worker(String mode,boolean enabled){
        long overdue=jdbc.queryForObject("SELECT COUNT(*) FROM publication_destinations WHERE current AND status='SCHEDULED' AND execution_mode=? AND scheduled_at<CURRENT_TIMESTAMP-INTERVAL '2 minutes'",Long.class,mode);
        var rows=jdbc.query("SELECT last_success,failures FROM worker_heartbeats WHERE name=?",(r,n)->{var success=r.getTimestamp("last_success");return new Worker(mode,"",success==null?null:success.toInstant(),r.getInt("failures"),overdue);},mode);
        Worker row=rows.isEmpty()?new Worker(mode,"",null,0,overdue):rows.get(0);
        String state=!enabled?"DISABLED":row.failures()>0?"FAILED":row.lastSuccess()==null||row.lastSuccess().isBefore(Instant.now().minusSeconds(90))?"STALE":overdue>0?"DELAYED":"OK";
        return new Worker(mode,state,row.lastSuccess(),row.failures(),overdue);
    }
}
