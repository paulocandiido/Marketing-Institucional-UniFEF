package com.mkservice.mkoperation.bootstrap;

import com.mkservice.mkoperation.security.PasswordPolicy;
import com.mkservice.mkoperation.integration.meta.InstagramTestScope;
import com.mkservice.mkoperation.integration.meta.MetaSettings;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.Arrays;
import java.util.Base64;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/** Shared checks run before a server datasource or other application beans can initialize. */
final class ServerSafetyChecks {
    private ServerSafetyChecks() { }

    static void validate(Environment environment, boolean preview) {
        try {
            validateCommon(environment, preview);
            // Preparatory profiles must not expand the authorized lab into production.
            for(String flag:new String[]{"mkoperation.meta.enabled","mkoperation.real-publishing.enabled",
                    "mkoperation.real-publishing.stories-enabled","mkoperation.real-publishing.carousels-enabled",
                    "mkoperation.real-publishing.scheduling-enabled","mkoperation.real-publishing.reels-enabled"}){
                if(environment.getProperty(flag,Boolean.class,false)){throw invalid();}
            }
            for(String flag:new String[]{"mkoperation.simulation.enabled","mkoperation.scheduler.enabled"}){
                if(environment.getProperty(flag,Boolean.class,false)!=preview){throw invalid();}
            }
            if(environment.getProperty("mkoperation.bootstrap.enabled",Boolean.class,false)){
                PasswordPolicy.validate(environment.getRequiredProperty("MKOP_BOOTSTRAP_PASSWORD"));
            }
        }catch(RuntimeException exception){throw invalid();}
    }

    static void validateLinuxInstagramTest(Environment environment) {
        try {
            if (!Arrays.equals(environment.getActiveProfiles(), new String[]{InstagramTestScope.PROFILE})) {
                throw invalidInstagramTest();
            }
            validateCommon(environment, false);
            if (environment.getRequiredProperty("server.port", Integer.class) != 8080
                    || !"jdbc:postgresql://127.0.0.1:5432/mkoperation_staging".equals(environment.getRequiredProperty("spring.datasource.url"))
                    || environment.getProperty("mkoperation.bootstrap.enabled", Boolean.class, false)
                    || environment.getProperty("mkoperation.simulation.enabled", Boolean.class, false)
                    || environment.getProperty("mkoperation.scheduler.enabled", Boolean.class, false)
                    || !environment.getProperty("mkoperation.real-publishing.enabled", Boolean.class, false)) {
                throw invalidInstagramTest();
            }
            String[] usernames = environment.getRequiredProperty("mkoperation.real-publishing.allowed-usernames").split(",", -1);
            Set<String> allowed = Arrays.stream(usernames).map(String::strip)
                    .map(name -> name.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toUnmodifiableSet());
            if (usernames.length != 2 || !allowed.equals(InstagramTestScope.USERNAMES)) {
                throw invalidInstagramTest();
            }
            // This constructor only validates local configuration; it makes no Meta requests.
            MetaSettings meta = new MetaSettings(environment);
            if (!meta.enabled()) { throw invalidInstagramTest(); }
            URI origin = URI.create(environment.getRequiredProperty("mkoperation.server.public-origin"));
            URI publicBase = URI.create(environment.getRequiredProperty("mkoperation.real-publishing.public-base-uri"));
            if (!safePublicBase(publicBase) || !sameOrigin(origin, publicBase)
                    || !sameOrigin(origin, meta.redirectUri())
                    || !"/api/meta/instagram/callback".equals(meta.redirectUri().getRawPath())) {
                throw invalidInstagramTest();
            }
            // Parse every optional capability before application beans can initialize.
            for (String flag : new String[]{"mkoperation.real-publishing.stories-enabled",
                    "mkoperation.real-publishing.carousels-enabled", "mkoperation.real-publishing.scheduling-enabled",
                    "mkoperation.real-publishing.reels-enabled"}) {
                environment.getProperty(flag, Boolean.class, false);
            }
        } catch (RuntimeException exception) {
            throw invalidInstagramTest();
        }
    }

    private static void validateCommon(Environment environment, boolean preview) {
            if(environment.acceptsProfiles(Profiles.of("local-demo","instagram-lab"))
                    || preview && !Arrays.equals(environment.getActiveProfiles(), new String[]{"linux-preview"})
                    || !"127.0.0.1".equals(environment.getProperty("server.address"))) { throw invalid(); }
            int port=environment.getRequiredProperty("server.port",Integer.class);
            if(port<1024||port>65535||Set.of(8088,8089,8090).contains(port)){throw invalid();}
            String database=environment.getRequiredProperty("spring.datasource.url");
            if(!database.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]{1,5}/mkoperation(?:_production|_staging)?")){throw invalid();}
            URI db=URI.create(database.substring("jdbc:".length()));
            if(db.getPort()<1024||db.getPort()>65535){throw invalid();}
            String username=environment.getRequiredProperty("spring.datasource.username");
            String password=environment.getRequiredProperty("spring.datasource.password");
            if(!username.matches("[A-Za-z_][A-Za-z0-9_]{2,62}")||username.equalsIgnoreCase("postgres")
                    ||username.toLowerCase(Locale.ROOT).startsWith("codex_")||password.isBlank()||password.length()<16||password.contains("${")){throw invalid();}
            URI origin=URI.create(environment.getRequiredProperty("mkoperation.server.public-origin"));
            String host=origin.getHost();
            if(host!=null){host=host.toLowerCase(Locale.ROOT);}
            if(!"https".equals(origin.getScheme())||host==null||!host.matches("(?i)[a-z0-9][a-z0-9.-]*\\.[a-z]{2,}")
                    ||host.equalsIgnoreCase("localhost")||host.endsWith(".localhost")||host.endsWith(".local")
                    ||host.endsWith(".invalid")||host.endsWith(".test")||origin.getRawUserInfo()!=null
                    ||origin.getRawQuery()!=null||origin.getRawFragment()!=null||origin.getPort()!=-1&&origin.getPort()!=443
                    ||!Set.of("","/").contains(origin.getRawPath())){throw invalid();}
            if(!environment.getProperty("server.servlet.session.cookie.secure",Boolean.class,false)
                    ||!environment.getProperty("server.servlet.session.cookie.http-only",Boolean.class,false)
                    ||!"lax".equalsIgnoreCase(environment.getProperty("server.servlet.session.cookie.same-site"))
                    ||!(preview?"MKOP_PREVIEW_SESSION":"MKOP_SERVER_SESSION").equals(environment.getProperty("server.servlet.session.cookie.name"))
                    ||!"native".equalsIgnoreCase(environment.getProperty("server.forward-headers-strategy"))
                    ||!"127\\.0\\.0\\.1".equals(environment.getProperty("server.tomcat.remoteip.internal-proxies"))
                    ||!"validate".equals(environment.getProperty("spring.jpa.hibernate.ddl-auto"))
                    ||!environment.getProperty("spring.flyway.clean-disabled",Boolean.class,false)){throw invalid();}
            byte[] mfaKey=Base64.getDecoder().decode(environment.getRequiredProperty("mkoperation.security.mfa-key"));
            try{if(mfaKey.length!=32){throw invalid();}}finally{Arrays.fill(mfaKey,(byte)0);}
            if(!environment.getProperty("mkoperation.security.reauthentication-required",Boolean.class,false)){throw invalid();}
    }

    private static boolean safePublicBase(URI base) {
        return "https".equals(base.getScheme()) && base.getHost() != null
                && base.getRawUserInfo() == null && base.getRawQuery() == null && base.getRawFragment() == null
                && Set.of("", "/").contains(base.getRawPath());
    }

    private static boolean sameOrigin(URI first, URI second) {
        return first.getScheme().equals(second.getScheme()) && first.getHost() != null && second.getHost() != null
                && first.getHost().equalsIgnoreCase(second.getHost()) && effectivePort(first) == effectivePort(second);
    }

    private static int effectivePort(URI uri) {
        return uri.getPort() == -1 ? 443 : uri.getPort();
    }

    private static IllegalStateException invalid(){
        return new IllegalStateException("Configuração do servidor inválida. Confira origem HTTPS, banco autenticado exclusivo, sessão segura, chave MFA, reautenticação e proxy local. Publicação real permanece desativada nesta etapa.");
    }

    private static IllegalStateException invalidInstagramTest() {
        return new IllegalStateException("Configuração do teste Instagram Linux inválida. Confira perfil exclusivo, banco staging autenticado, HTTPS, sessão segura, MFA, Meta e os dois perfis autorizados.");
    }
}
