package com.mkservice.mkoperation.bootstrap;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LocalDemoConfigurationTest {
    @Test void refusesTheRealDatabaseBeforeOpeningAConnection(){
        var env=new MockEnvironment().withProperty("MKOP_DEMO_DB_URL","jdbc:postgresql://127.0.0.1:5432/mkoperation").withProperty("server.address","127.0.0.1");
        assertThrows(IllegalStateException.class,()->new LocalDemoConfiguration().localDemoDataSource(env));
    }
    @Test void refusesRemoteHostsBeforeOpeningAConnection(){
        var env=new MockEnvironment().withProperty("MKOP_DEMO_DB_URL","jdbc:postgresql://example.invalid:5432/mkoperation_demo").withProperty("server.address","127.0.0.1");
        assertThrows(IllegalStateException.class,()->new LocalDemoConfiguration().localDemoDataSource(env));
    }
    @Test void refusesExternalBindingAndUrlParameters(){
        var env=new MockEnvironment().withProperty("MKOP_DEMO_DB_URL","jdbc:postgresql://127.0.0.1:5555/mkoperation_demo").withProperty("server.address","0.0.0.0");
        assertThrows(IllegalStateException.class,()->new LocalDemoConfiguration().localDemoDataSource(env));
        env.withProperty("server.address","127.0.0.1").withProperty("MKOP_DEMO_DB_URL","jdbc:postgresql://127.0.0.1:5555/mkoperation_demo?currentSchema=public");
        assertThrows(IllegalStateException.class,()->new LocalDemoConfiguration().localDemoDataSource(env));
    }
}
