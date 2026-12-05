package com.mkservice.mkoperation.bootstrap;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ApplicationUpdatePolicyTest {
    @TempDir static Path area;
    private static final String SETTINGS="BOOT-INF/classes/application.properties";
    private static final String OLD="spring.servlet.multipart.max-file-size=50MB\nspring.servlet.multipart.max-request-size=85MB\nspring.jpa.hibernate.ddl-auto=none\n";
    private static final String NEW=OLD.replace("50MB","1000000000B").replace("85MB","1005000000B");
    @BeforeAll static void compileTheActualDeploymentValidator()throws Exception{
        Path log=area.resolve("compiler.txt");
        var process=new ProcessBuilder(executable("javac"),"-d",area.toString(),
                Path.of("deployment/linux/ValidateApplicationUpdate.java").toAbsolutePath().toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{assertTrue(process.waitFor(20,TimeUnit.SECONDS));assertEquals(0,process.exitValue(),Files.readString(log));}
        finally{if(process.isAlive())process.destroyForcibly();}
    }
    @Test void acceptsOnlyTheApprovedCeilingsAndSupportsLaterCodeUpdates()throws Exception{
        assertEquals(0,check(entries(OLD),entries(NEW)));
        assertEquals(0,check(entries(NEW),entries(NEW)));
        assertEquals(0,check(entries(OLD.replace("\n","\r\n")),entries(NEW.replace("\n","\r\n"))));
    }
    @Test void refusesUnrelatedSettingsMigrationsMissingResourcesAndUnapprovedLimits()throws Exception{
        for(String changed:new String[]{NEW.replace("ddl-auto=none","ddl-auto=create"),
                NEW.replace("1000000000B","2000000000B"),NEW.replace("1005000000B","-1"),
                NEW+"spring.servlet.multipart.max-file-size=1000000000B\n",NEW.replace("spring.servlet.multipart.max-file-size=1000000000B\n",""),OLD}){
            assertNotEquals(0,check(entries(OLD),entries(changed)));
        }
        var migration=entries(NEW);migration.put("BOOT-INF/classes/db/migration/V1.sql","DROP TABLE example;");
        assertNotEquals(0,check(entries(OLD),migration));
        var profile=entries(NEW);profile.put("BOOT-INF/classes/application-linux-instagram-test.properties","mkoperation.meta.enabled=false\n");
        assertNotEquals(0,check(entries(OLD),profile));
        var missing=entries(NEW);missing.remove("BOOT-INF/classes/db/migration/V1.sql");
        assertNotEquals(0,check(entries(OLD),missing));
        var additional=entries(NEW);additional.put("BOOT-INF/classes/db/migration/V99.sql","SELECT 1;");
        assertNotEquals(0,check(entries(OLD),additional));
    }
    private static Map<String,String> entries(String settings){
        var result=new LinkedHashMap<String,String>();result.put(SETTINGS,settings);
        result.put("BOOT-INF/classes/db/migration/V1.sql","CREATE TABLE example(id UUID PRIMARY KEY);\n");
        result.put("BOOT-INF/classes/application-linux-instagram-test.properties","mkoperation.meta.enabled=true\n");
        return result;
    }
    private static int check(Map<String,String> old,Map<String,String> next)throws Exception{
        Path first=archive(old),second=archive(next),log=area.resolve(UUID.randomUUID()+".log");
        var process=new ProcessBuilder(executable("java"),"-cp",area.toString(),"ValidateApplicationUpdate",first.toString(),second.toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{assertTrue(process.waitFor(10,TimeUnit.SECONDS));return process.exitValue();}
        finally{if(process.isAlive())process.destroyForcibly();}
    }
    private static Path archive(Map<String,String> entries)throws Exception{
        Path file=area.resolve(UUID.randomUUID()+".jar");
        try(var zip=new ZipOutputStream(Files.newOutputStream(file))){
            for(var entry:entries.entrySet()){
                zip.putNextEntry(new ZipEntry(entry.getKey()));zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            }
        }
        return file;
    }
    private static String executable(String tool){return Path.of(System.getProperty("java.home"),"bin",tool+(System.getProperty("os.name").startsWith("Windows")?".exe":"")).toString();}
}
