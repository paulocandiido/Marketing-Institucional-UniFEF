package com.mkservice.mkoperation.integration.meta;

import java.util.Set;

/** Owner-approved scope of the online integration rehearsal; never a production allowlist. */
public final class InstagramTestScope {
    public static final String PROFILE = "linux-instagram-test";
    public static final Set<String> USERNAMES = Set.of("curso.sistemas", "instituicaofef");
    private InstagramTestScope() { }
}
