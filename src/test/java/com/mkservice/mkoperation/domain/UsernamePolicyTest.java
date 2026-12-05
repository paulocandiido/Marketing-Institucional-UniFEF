package com.mkservice.mkoperation.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class UsernamePolicyTest {
    @Test
    void normalizesCaseAndRepeatedSpacesWithoutJoiningNames() {
        assertThat(UsernamePolicy.requireValid("  Guilherme   Moraes  ")).isEqualTo("guilherme moraes");
        assertThat(UsernamePolicy.normalize("GUILHERME MORAES")).isEqualTo("guilherme moraes");
        assertThat(UsernamePolicy.normalize("guilhermemoraes")).isNotEqualTo("guilherme moraes");
        assertThat(UsernamePolicy.normalize(null)).isEmpty();
    }

    @Test
    void preservesExistingLoginIdentifiersAndLimits() {
        for (String value : new String[]{"paulo.candido", "lab.management", "ana", "user_123-test"}) {
            assertThat(UsernamePolicy.requireValid(value)).isEqualTo(value);
        }
        assertThat(UsernamePolicy.requireValid("a".repeat(100))).hasSize(100);
    }

    @Test
    void rejectsInvalidCharactersControlsAndLengthsAfterNormalization() {
        for (String value : new String[]{null, "", "   ", "  ab  ", "a".repeat(101),
                "Nome\tSobrenome", "Nome\nSobrenome", "Nome\u00a0Sobrenome", "nome@dominio", "<script>", "nome'outro"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> UsernamePolicy.requireValid(value));
        }
    }
}
