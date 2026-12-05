package com.mkservice.mkoperation.integration.meta;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MetaTokenVaultTest {
    private final MetaTokenVault vault = new MetaTokenVault(new MetaSettings(MetaSettingsTest.configuredEnvironment()));
    private final UUID accountId = UUID.randomUUID();
    private static final String USER_ID = "17841400000000";
    private static final String TEST_TOKEN = "synthetic-unit-test-token-not-valid-at-meta";

    @Test
    void roundTripUsesDifferentNoncesAndDoesNotStorePlaintext() {
        byte[] first = vault.encrypt(accountId, USER_ID, TEST_TOKEN);
        byte[] second = vault.encrypt(accountId, USER_ID, TEST_TOKEN);
        assertEquals(TEST_TOKEN, vault.decrypt(accountId, USER_ID, first));
        assertFalse(Arrays.equals(first, second));
        assertFalse(new String(first, StandardCharsets.ISO_8859_1).contains(TEST_TOKEN));
        assertEquals(1, first[0]);
    }

    @Test
    void tamperingOrMovingCiphertextToAnotherProfileIsRejected() {
        byte[] ciphertext = vault.encrypt(accountId, USER_ID, TEST_TOKEN);
        assertSanitized(() -> vault.decrypt(UUID.randomUUID(), USER_ID, ciphertext));
        assertSanitized(() -> vault.decrypt(accountId, "17841411111111", ciphertext));
        ciphertext[ciphertext.length - 1] ^= 1;
        assertSanitized(() -> vault.decrypt(accountId, USER_ID, ciphertext));
        assertSanitized(() -> vault.decrypt(accountId, USER_ID, new byte[12]));
        ciphertext[0] = 2;
        assertSanitized(() -> vault.decrypt(accountId, USER_ID, ciphertext));
    }

    @Test
    void anotherKeyCannotDecryptExistingAuthorization() {
        byte[] anotherKey = new byte[32];
        Arrays.fill(anotherKey, (byte) 7);
        MetaTokenVault other = new MetaTokenVault(new MetaSettings(MetaSettingsTest.configuredEnvironment()
                .withProperty("mkoperation.meta.token-key", Base64.getEncoder().encodeToString(anotherKey))));
        byte[] ciphertext = vault.encrypt(accountId, USER_ID, TEST_TOKEN);
        assertSanitized(() -> other.decrypt(accountId, USER_ID, ciphertext));
    }

    private static void assertSanitized(org.junit.jupiter.api.function.Executable action) {
        var exception = assertThrows(IllegalStateException.class, action);
        assertFalse(exception.toString().contains(TEST_TOKEN));
        assertNull(exception.getCause());
    }
}
