package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.dto.ChangeInstagramAccountStatusRequest;
import com.mkservice.mkoperation.dto.CreateInstagramAccountRequest;
import com.mkservice.mkoperation.dto.InstagramAccountResponse;
import com.mkservice.mkoperation.dto.UpdateInstagramAccountRequest;
import com.mkservice.mkoperation.service.InstagramAccountService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/instagram-accounts")
public class InstagramAccountController {
    private final InstagramAccountService accounts;
    public InstagramAccountController(InstagramAccountService accounts) { this.accounts = accounts; }

    @GetMapping
    public Page<InstagramAccountResponse> list(@PageableDefault(size = 20, sort = "displayName") Pageable pageable) {
        return accounts.list(pageable);
    }

    @GetMapping("/{id}")
    public InstagramAccountResponse get(@PathVariable UUID id) { return accounts.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InstagramAccountResponse create(@Valid @RequestBody CreateInstagramAccountRequest request) {
        return accounts.create(request);
    }

    @PutMapping("/{id}")
    public InstagramAccountResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateInstagramAccountRequest request) {
        return accounts.update(id, request);
    }

    @PatchMapping("/{id}/status")
    public InstagramAccountResponse changeStatus(@PathVariable UUID id, @Valid @RequestBody ChangeInstagramAccountStatusRequest request) {
        return accounts.changeStatus(id, request.active(), request.version());
    }
}
