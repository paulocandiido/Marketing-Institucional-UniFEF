package com.mkservice.mkoperation.domain;

import java.util.Locale;

/** Personal login identifiers; Instagram handles follow their own policy. */
public final class UsernamePolicy {
    public static final String INPUT_PATTERN = "^[a-zA-Z0-9._ -]{3,100}$";

    private UsernamePolicy() { }

    public static String normalize(String value) {
        return value == null ? "" : value.strip().replaceAll(" +", " ").toLowerCase(Locale.ROOT);
    }

    public static String requireValid(String value) {
        String normalized = normalize(value);
        if (value == null || value.length() > 100 || !normalized.matches(INPUT_PATTERN)) {
            throw new IllegalArgumentException("Usuário inválido.");
        }
        return normalized;
    }
}
