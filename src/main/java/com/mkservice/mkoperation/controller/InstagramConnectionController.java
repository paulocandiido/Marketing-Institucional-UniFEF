package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.dto.InstagramConnectionDtos.*;
import com.mkservice.mkoperation.integration.meta.MetaSettings;
import com.mkservice.mkoperation.service.InstagramConnectionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class InstagramConnectionController {
    private final InstagramConnectionService connections;
    private final MetaSettings settings;
    public InstagramConnectionController(InstagramConnectionService connections, MetaSettings settings) {
        this.connections = connections;
        this.settings = settings;
    }

    @GetMapping("/api/meta/instagram/config")
    public ResponseEntity<ConfigurationResponse> configuration() { return noStore(new ConfigurationResponse(settings.enabled())); }

    @GetMapping("/api/instagram-accounts/{id}/connection")
    public ResponseEntity<ConnectionResponse> get(@PathVariable UUID id) { return noStore(connections.get(id)); }

    @PostMapping("/api/instagram-accounts/{id}/connection/authorize")
    public ResponseEntity<AuthorizationResponse> authorize(@PathVariable UUID id, @Valid @RequestBody AuthorizeRequest body,
            HttpServletRequest request) { return noStore(connections.authorize(id, body.version(), request)); }

    @GetMapping("/api/meta/instagram/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String state,
            @RequestParam(required = false) String code, @RequestParam(required = false) String error,
            HttpServletRequest request) {
        String outcome = connections.callback(state, code, error, request);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .location(URI.create("/?instagram_connection=" + outcome + "#/profiles")).build();
    }

    @PostMapping("/api/instagram-accounts/{id}/connection/refresh")
    public ResponseEntity<ConnectionResponse> refresh(@PathVariable UUID id) { return noStore(connections.refresh(id)); }

    @DeleteMapping("/api/instagram-accounts/{id}/connection")
    public ResponseEntity<Void> disconnect(@PathVariable UUID id) {
        connections.disconnect(id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static <T> ResponseEntity<T> noStore(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
}
