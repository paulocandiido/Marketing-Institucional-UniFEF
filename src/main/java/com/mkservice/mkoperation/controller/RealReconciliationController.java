package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.service.RealReconciliationService;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/publications/destinations/{id}/reconciliation")
public class RealReconciliationController {
    private final RealReconciliationService service;
    public RealReconciliationController(RealReconciliationService service){this.service=service;}
    @PostMapping("/candidates") public ResponseEntity<java.util.List<RealReconciliationService.Evidence>> candidates(@PathVariable UUID id,@RequestBody RealReconciliationService.Request request){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.candidates(id,request.revision()));}
    @PostMapping("/inspect") public ResponseEntity<RealReconciliationService.Evidence> inspect(@PathVariable UUID id,@RequestBody RealReconciliationService.Request request){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.verify(id,request,false));}
    @PostMapping public ResponseEntity<Void> confirm(@PathVariable UUID id,@RequestBody RealReconciliationService.Request request){service.verify(id,request,true);return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();}
}
