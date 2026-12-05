package com.mkservice.mkoperation.integration.meta;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** Authenticated encryption; the same ciphertext cannot be moved to another account. */
@Component
public final class MetaTokenVault {
    private static final byte ENVELOPE_VERSION = 1;
    private static final int NONCE_BYTES = 12;
    private static final int MAX_TOKEN_BYTES = 16384;
    private final MetaSettings settings;
    private final SecureRandom random = new SecureRandom();

    public MetaTokenVault(MetaSettings settings) { this.settings = settings; }

    public byte[] encrypt(UUID accountId, String instagramUserId, String token) {
        byte[] associatedData = associatedData(accountId, instagramUserId);
        if (token == null || token.isBlank()) { throw failure(); }
        byte[] plaintext = token.getBytes(StandardCharsets.UTF_8);
        if (plaintext.length > MAX_TOKEN_BYTES) { Arrays.fill(plaintext, (byte) 0); throw failure(); }
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] key = settings.tokenKey();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(associatedData);
            byte[] ciphertext = cipher.doFinal(plaintext);
            return ByteBuffer.allocate(1 + NONCE_BYTES + ciphertext.length)
                    .put(ENVELOPE_VERSION).put(nonce).put(ciphertext).array();
        } catch (GeneralSecurityException exception) {
            throw failure();
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    public String decrypt(UUID accountId, String instagramUserId, byte[] envelope) {
        byte[] associatedData = associatedData(accountId, instagramUserId);
        if (envelope == null || envelope.length < 1 + NONCE_BYTES + 16 + 1
                || envelope.length > 1 + NONCE_BYTES + 16 + MAX_TOKEN_BYTES || envelope[0] != ENVELOPE_VERSION) {
            throw failure();
        }
        byte[] key = settings.tokenKey();
        byte[] plaintext = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, envelope, 1, NONCE_BYTES));
            cipher.updateAAD(associatedData);
            plaintext = cipher.doFinal(envelope, 1 + NONCE_BYTES, envelope.length - 1 - NONCE_BYTES);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException exception) {
            throw failure();
        } finally {
            Arrays.fill(key, (byte) 0);
            if (plaintext != null) { Arrays.fill(plaintext, (byte) 0); }
        }
    }

    private static byte[] associatedData(UUID accountId, String instagramUserId) {
        if (accountId == null || instagramUserId == null || !instagramUserId.matches("[0-9]{1,100}")) { throw failure(); }
        return ("mkoperation:meta:v1:" + accountId + ":" + instagramUserId).getBytes(StandardCharsets.UTF_8);
    }

    private static IllegalStateException failure() {
        return new IllegalStateException("Não foi possível acessar a autorização criptografada do Instagram.");
    }
}
