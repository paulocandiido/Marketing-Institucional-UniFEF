package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SecurityAuditService {
    private final AuditLogRepository audit;
    public SecurityAuditService(AuditLogRepository audit) { this.audit = audit; }

    @Transactional
    public void login(UUID userId) {
        audit.save(new AuditLog(userId, "LOGIN_SUCCEEDED", "USER", userId, "Sessão autenticada."));
    }
}
