package com.mkservice.mkoperation.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstagramAccountTest {
    private final User registrant = new User("Pessoa", "pessoa", "pessoa@example.invalid",
            Role.MANAGEMENT, "synthetic-test-hash");

    @Test
    void accountTypeDeterminesWhetherACourseIsRequired() {
        assertThrows(IllegalArgumentException.class, () -> new InstagramAccount(
                InstagramAccountType.COURSE, null, "curso", "Curso", registrant));
        assertThrows(IllegalArgumentException.class, () -> new InstagramAccount(
                InstagramAccountType.INSTITUTIONAL, new Course("Curso"), "fef", "FEF", registrant));
    }

    @Test
    void metadataIsNormalizedAndCannotChangeTypeOrCourse() {
        Course course = new Course("Curso");
        InstagramAccount account = new InstagramAccount(InstagramAccountType.COURSE, course,
                " Curso.Perfil ", " Curso ", registrant);
        assertEquals("curso.perfil", account.getUsername());
        assertEquals("Curso", account.getDisplayName());
        assertTrue(account.updateMetadata("novo.perfil", "Novo nome"));
        assertEquals(InstagramAccountType.COURSE, account.getType());
        assertEquals(course, account.getCourse());
        assertFalse(account.updateMetadata("NOVO.PERFIL", " Novo nome "));
    }

    @Test
    void invalidMetadataDoesNotPartiallyModifyTheAccount() {
        InstagramAccount account = new InstagramAccount(InstagramAccountType.INSTITUTIONAL,
                null, "instituicao", "Instituição", registrant);
        assertThrows(IllegalArgumentException.class, () -> account.updateMetadata("novo", "   "));
        assertThrows(IllegalArgumentException.class, () -> account.updateMetadata("https://example.invalid", "Nome"));
        assertEquals("instituicao", account.getUsername());
        assertEquals("Instituição", account.getDisplayName());
    }

    @Test
    void statusChangesAreIdempotent() {
        InstagramAccount account = new InstagramAccount(InstagramAccountType.INSTITUTIONAL,
                null, "instituicao", "Instituição", registrant);
        assertTrue(account.isActive());
        assertFalse(account.setActive(true));
        assertTrue(account.setActive(false));
        assertFalse(account.isActive());
        assertFalse(account.setActive(false));
    }
}
