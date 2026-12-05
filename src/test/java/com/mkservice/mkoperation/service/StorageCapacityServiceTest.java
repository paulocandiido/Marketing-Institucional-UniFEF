package com.mkservice.mkoperation.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StorageCapacityServiceTest {
    @Test void quotaIncludesAllRetainedRevisionsAndAllowsTheExactLimit(){
        var jdbc=mock(JdbcTemplate.class);when(jdbc.queryForObject("SELECT COALESCE(SUM(octet_length(data)),0) FROM publication_media",Long.class)).thenReturn(4800L);
        var service=new StorageCapacityService(jdbc,5000);service.requireCapacity(200);
        var error=assertThrows(ResponseStatusException.class,()->service.requireCapacity(201));assertEquals(507,error.getStatusCode().value());
        verify(jdbc,times(2)).execute("SELECT pg_advisory_xact_lock(853212994)");assertTrue(service.usage().nearingLimit());
    }
    @Test void invalidQuotaOrOverflowingUploadIsRejected(){
        var jdbc=mock(JdbcTemplate.class);assertThrows(IllegalArgumentException.class,()->new StorageCapacityService(jdbc,0));
        var service=new StorageCapacityService(jdbc,5000);assertThrows(ResponseStatusException.class,()->service.requireCapacity(Long.MAX_VALUE));
        assertThrows(ResponseStatusException.class,()->service.requireCapacity(-1));
    }
}
