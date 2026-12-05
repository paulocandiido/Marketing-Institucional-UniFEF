package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.dto.UserInvitationDtos.*;
import com.mkservice.mkoperation.service.UserInvitationService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class UserInvitationController {
    private final UserInvitationService invitations;
    public UserInvitationController(UserInvitationService invitations) { this.invitations=invitations; }

    @PostMapping("/api/users/invitations")
    public ResponseEntity<Issued> create(@Valid @RequestBody CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(invitations.create(request));
    }
    @PostMapping("/api/users/{userId}/invitation")
    public ResponseEntity<Issued> reissue(@PathVariable UUID userId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invitations.reissue(userId));
    }
    @PostMapping("/api/account-activation/inspect")
    public ResponseEntity<Preview> inspect(@RequestBody InspectRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invitations.inspect(request.token()));
    }
    @PostMapping("/api/account-activation")
    public ResponseEntity<Void> activate(@RequestBody ActivateRequest request) {
        invitations.activate(request);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
