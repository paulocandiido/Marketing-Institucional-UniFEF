package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.dto.PasswordRecoveryDtos.*;
import com.mkservice.mkoperation.service.PasswordRecoveryService;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class PasswordRecoveryController {
    private final PasswordRecoveryService recovery;
    private final com.mkservice.mkoperation.service.RecoveryMailOutbox mail;
    public PasswordRecoveryController(PasswordRecoveryService recovery,com.mkservice.mkoperation.service.RecoveryMailOutbox mail){this.recovery=recovery;this.mail=mail;}
    @PostMapping("/api/users/{userId}/password-recovery/email")
    public ResponseEntity<Void> email(@PathVariable UUID userId){
        mail.sendByManagement(userId);return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }
    @PostMapping("/api/me/password")
    public ResponseEntity<Void> change(@RequestBody ChangePasswordRequest request){
        recovery.changePassword(request);return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    @PostMapping("/api/me/recovery-key")
    public ResponseEntity<Issued> emergency(@RequestBody CurrentPasswordRequest request){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(recovery.issueEmergency(request));
    }
    @PostMapping("/api/users/{userId}/password-recovery")
    public ResponseEntity<Issued> issue(@PathVariable UUID userId){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(recovery.issue(userId));
    }
    @PostMapping("/api/password-recovery/inspect")
    public ResponseEntity<Preview> inspect(@RequestBody InspectRequest request){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(recovery.inspect(request.token()));
    }
    @PostMapping("/api/password-recovery")
    public ResponseEntity<Void> reset(@RequestBody ResetRequest request){
        recovery.reset(request);return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
