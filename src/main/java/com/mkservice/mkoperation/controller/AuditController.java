package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.dto.AuditDtos.AuditPage;
import com.mkservice.mkoperation.dto.UserDirectoryView;
import com.mkservice.mkoperation.service.AuditQueryService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuditController {
    private final AuditQueryService audit;
    public AuditController(AuditQueryService audit){this.audit=audit;}
    @GetMapping("/api/audit")
    public AuditPage list(@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue="ALL") String category,@RequestParam(required=false) UUID actorId,
            @RequestParam(defaultValue="TEAM") UserDirectoryView directory,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        return audit.list(from,to,category,actorId,directory,page,size);
    }
}
