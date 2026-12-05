package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.service.NotificationService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService service;
    public NotificationController(NotificationService service){this.service=service;}
    @GetMapping public ResponseEntity<NotificationService.Inbox> inbox(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.inbox());}
    @PostMapping("/{key}/read") public ResponseEntity<Void> read(@PathVariable String key){service.read(key);return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();}
}
