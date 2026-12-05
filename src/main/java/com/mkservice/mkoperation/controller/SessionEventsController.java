package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.security.CurrentActor;
import com.mkservice.mkoperation.security.SessionEvents;
import com.mkservice.mkoperation.security.SessionAsyncContinuation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class SessionEventsController {
    private final CurrentActor actor;private final SessionEvents events;
    public SessionEventsController(CurrentActor actor,SessionEvents events){this.actor=actor;this.events=events;}
    @GetMapping(value="/api/session/events",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(HttpServletRequest request){
        var user=actor.requireUser();request.setAttribute(SessionAsyncContinuation.AUTHENTICATED_USER,user.getId());
        return events.subscribe(user.getId());
    }
}
