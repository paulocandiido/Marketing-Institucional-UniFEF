package com.mkservice.mkoperation.security;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;

class SignedMediaDiagnosticsFilterTest {
    final Logger logger=(Logger)LoggerFactory.getLogger(SignedMediaDiagnosticsFilter.class);
    final ListAppender<ILoggingEvent> events=new ListAppender<>();
    final String path="/api/meta/media/"+UUID.randomUUID()+"/"+UUID.randomUUID();
    @BeforeEach void start(){events.start();logger.addAppender(events);}
    @AfterEach void end(){logger.detachAppender(events);events.stop();}
    @Test void recordsResultWithoutSignatureCookiesAuthorizationOrRawRange()throws Exception{
        var request=new MockHttpServletRequest("GET",path);request.setServletPath(path);
        request.setQueryString("signature=private-signed-capability&access_token=private-token");
        request.addHeader("Authorization","Bearer private-token");request.addHeader("Cookie","private-session");request.addHeader("Range","private-range");
        var response=new MockHttpServletResponse();
        new SignedMediaDiagnosticsFilter().doFilter(request,response,(req,res)->{((jakarta.servlet.http.HttpServletResponse)res).setStatus(206);});
        assertEquals(206,response.getStatus());assertEquals(1,events.list.size());
        String log=events.list.get(0).getFormattedMessage();assertTrue(log.contains("status=206 range=true"));assertFalse(log.contains("private"));assertFalse(log.contains("signature"));assertFalse(log.contains("access_token"));assertFalse(log.contains("/api/"));
    }
    @Test void deniedMediaKeepsItsStatusAndIsNeverMadePublic()throws Exception{
        var request=new MockHttpServletRequest("HEAD",path);var response=new MockHttpServletResponse();
        new SignedMediaDiagnosticsFilter().doFilter(request,response,(req,res)->{((jakarta.servlet.http.HttpServletResponse)res).setStatus(404);});
        assertEquals(404,response.getStatus());assertTrue(events.list.get(0).getFormattedMessage().contains("method=HEAD status=404"));assertEquals(0,response.getContentAsByteArray().length);
    }
    @Test void unrelatedOrMalformedPathsAreNotLogged()throws Exception{
        var filter=new SignedMediaDiagnosticsFilter();
        for(String value:java.util.List.of("/api/me","/api/meta/media/private/secret","/api/meta/media/../secret"))filter.doFilter(new MockHttpServletRequest("GET",value),new MockHttpServletResponse(),new MockFilterChain());
        assertTrue(events.list.isEmpty());
    }
    @Test void diagnosticVolumeIsBoundedWithoutLimitingDownloads()throws Exception{
        var filter=new SignedMediaDiagnosticsFilter();
        for(int i=0;i<125;i++){var response=new MockHttpServletResponse();filter.doFilter(new MockHttpServletRequest("GET",path),response,(req,res)->((jakarta.servlet.http.HttpServletResponse)res).setStatus(200));assertEquals(200,response.getStatus());}
        assertEquals(120,events.list.size());
    }
}
