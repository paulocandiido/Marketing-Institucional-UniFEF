package com.mkservice.mkoperation.repository;

import com.mkservice.mkoperation.domain.AuditLog;
import org.springframework.data.repository.Repository;

import java.util.UUID;

public interface AuditLogRepository extends Repository<AuditLog, UUID> {

    AuditLog save(AuditLog auditLog);
}
