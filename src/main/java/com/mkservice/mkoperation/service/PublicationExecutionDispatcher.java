package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.repository.PublicationStore;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class PublicationExecutionDispatcher {
    private final PublicationStore store;
    private final PublicationExecutor simulation;
    private final RealPublicationExecutor real;
    public PublicationExecutionDispatcher(PublicationStore store, PublicationExecutor simulation, RealPublicationExecutor real) {
        this.store = store; this.simulation = simulation; this.real = real;
    }
    public void execute(UUID destinationId) {
        var destination = store.destination(destinationId, false).orElse(null);
        if (destination == null) { return; }
        if ("REAL".equals(destination.executionMode())) { real.execute(destinationId); }
        else { simulation.execute(destinationId); }
    }
}
