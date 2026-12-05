package com.mkservice.mkoperation.security;

import java.nio.charset.StandardCharsets;

public final class PasswordPolicy {
    // Whole-value comparison only; never sent to an external service. Existing hashes are untouched.
    private static final java.util.Set<String> COMMON=java.util.Set.of(
            "12345678","123456789","1234567890","12345678910","123456789a","123456789abc",
            "00000000","11111111","22222222","33333333","44444444","55555555","66666666","77777777","88888888","99999999",
            "87654321","11223344","12121212","12341234","password","password1","password123","password1234","password!",
            "qwertyui","qwertyuiop","qwerty123","qwerty1234","asdfghjk","asdfghjkl","zxcvbnm123",
            "senha123","senha1234","senha12345","senhasenha","administrador","admin123","admin1234","admin12345",
            "changeme","changeme123","letmein123","welcome1","welcome123","iloveyou","abc12345","abc123456",
            "unifef123","unifef1234","unifefcomunica","centralunifef","fernandopolis");
    private PasswordPolicy() { }
    public static void validate(String password) {
        validate(password, false);
    }

    public static void validate(String password, boolean localDemo) {
        int minimumLength = localDemo ? 4 : 8;
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < minimumLength
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Senha fora da política de segurança.");
        }
        if(!localDemo&&COMMON.contains(java.text.Normalizer.normalize(password,java.text.Normalizer.Form.NFKC).strip().toLowerCase(java.util.Locale.ROOT)))
            throw new CommonPasswordException();
    }

    public static final class CommonPasswordException extends IllegalArgumentException {
        public CommonPasswordException(){super("Escolha uma senha menos comum.");}
    }
}
