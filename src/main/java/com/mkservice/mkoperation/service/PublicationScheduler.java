package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.repository.PublicationStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name="mkoperation.scheduler.enabled",havingValue="true")
public class PublicationScheduler {
    private final PublicationStore store;
    private final PublicationExecutionDispatcher executor;
    private final SchedulerHealthService health;
    public PublicationScheduler(PublicationStore store,PublicationExecutionDispatcher executor,SchedulerHealthService health){this.store=store;this.executor=executor;this.health=health;}
    @Scheduled(fixedDelay=5000)
    public void processDue(){int failures=0;for(var id:store.due()){try{executor.execute(id);}catch(RuntimeException exception){
        failures++;
        // The transaction rolls back; never infer success from a started command.
        org.slf4j.LoggerFactory.getLogger(getClass()).warn("Tentativa de envio adiada; destino={}",id);
    }}health.completed("SIMULATION",failures);}
}
