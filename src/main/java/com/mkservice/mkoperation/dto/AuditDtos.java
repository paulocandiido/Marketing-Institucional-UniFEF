package com.mkservice.mkoperation.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class AuditDtos {
    private AuditDtos(){ }
    public record Entry(UUID id,Instant createdAt,String actorName,String actionLabel,String resourceLabel){ }
    public record AuditPage(List<Entry> content,int page,int size,boolean hasNext,LocalDate from,LocalDate to){ }
}
