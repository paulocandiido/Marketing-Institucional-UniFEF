package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.service.OperationsHealthService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class OperationsHealthController {
    private final OperationsHealthService service;
    public OperationsHealthController(OperationsHealthService service){this.service=service;}
    @GetMapping("/api/operations/health") public ResponseEntity<OperationsHealthService.Health> health(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.health());}
}
