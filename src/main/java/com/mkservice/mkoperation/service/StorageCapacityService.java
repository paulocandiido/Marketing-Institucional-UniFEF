package com.mkservice.mkoperation.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StorageCapacityService {
    private final JdbcTemplate jdbc;private final long maximum;
    public StorageCapacityService(JdbcTemplate jdbc,@Value("${mkoperation.storage.media-limit-bytes:5368709120}")long maximum){
        if(maximum<1)throw new IllegalArgumentException("Media storage limit must be positive");this.jdbc=jdbc;this.maximum=maximum;
    }
    public record Usage(long usedBytes,long limitBytes,boolean nearingLimit) { }
    @Transactional(readOnly=true)
    public Usage usage(){long used=jdbc.queryForObject("SELECT COALESCE(SUM(octet_length(data)),0) FROM publication_media",Long.class);return new Usage(used,maximum,used>=maximum*0.9);}
    /** Called in the publication transaction; concurrent uploads cannot both consume the same allowance. */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void requireCapacity(long extra){
        jdbc.execute("SELECT pg_advisory_xact_lock(853212994)");
        if(extra<0||extra>maximum||usage().usedBytes()>maximum-extra)throw new ResponseStatusException(HttpStatus.INSUFFICIENT_STORAGE,"O limite de mídia da Central foi atingido. Procure a Direção antes de enviar mais arquivos.");
    }
}
