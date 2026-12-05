package com.mkservice.mkoperation.security;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PasswordPolicyTest {

    @Test
    void commonPasswordsAreRejectedOnlyWhenChoosingANewProductionPassword(){
        for(String common:java.util.List.of("12345678","Password","SENHA1234","unifef123"))
            assertThatIllegalArgumentException().isThrownBy(()->PasswordPolicy.validate(common)).withMessageNotContaining(common);
        assertThatCode(()->PasswordPolicy.validate("teste",true)).doesNotThrowAnyException();
        assertThatCode(()->PasswordPolicy.validate("Minha frase única",false)).doesNotThrowAnyException();
    }

    @Test
    void acceptsExactlyEightCharactersAndRejectsSevenWithoutEchoingTheInput() {
        String generated = UUID.randomUUID().toString();
        String tooShort = generated.substring(0, 7);

        assertThatCode(() -> PasswordPolicy.validate(generated.substring(0, 8)))
                .doesNotThrowAnyException();
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(tooShort))
                .withMessageNotContaining(tooShort);
    }

    @Test
    void minimumLengthCountsUnicodeCodePointsRatherThanUtf16Units() {
        String symbol = new String(Character.toChars(0x1F680));
        String sevenCodePoints = symbol.repeat(7);

        assertThatCode(() -> PasswordPolicy.validate(symbol.repeat(8))).doesNotThrowAnyException();
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(sevenCodePoints))
                .withMessageNotContaining(sevenCodePoints);
    }

    @Test
    void acceptsSeventyTwoUtf8BytesAndRejectsLongerUnicodeWithoutTruncating() {
        String symbol = new String(Character.toChars(0x1F680));
        String seventySixBytes = symbol.repeat(19);

        assertThatCode(() -> PasswordPolicy.validate(symbol.repeat(18))).doesNotThrowAnyException();
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(seventySixBytes))
                .withMessageNotContaining(seventySixBytes);
    }

    @Test
    void acceptsSeventyTwoAsciiBytesButRejectsTheSeventyThirdByte() {
        String generated = UUID.randomUUID().toString() + UUID.randomUUID();
        String overLimit = generated + UUID.randomUUID().toString().charAt(0);

        assertThatCode(() -> PasswordPolicy.validate(generated)).doesNotThrowAnyException();
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(overLimit))
                .withMessageNotContaining(overLimit);
    }

    @Test
    void rejectsMissingAndBlankInput() {
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(null));
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(" ".repeat(8)));
    }

    @Test
    void localDemoAcceptsFourCharactersWhileDefaultPolicyRejectsThem() {
        String generated = UUID.randomUUID().toString().substring(0, 4);
        assertThatCode(() -> PasswordPolicy.validate(generated, true)).doesNotThrowAnyException();
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(generated));
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(generated, false));
    }

    @Test
    void localDemoStillRejectsBlankTooShortAndOverlongInput() {
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(null, true));
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate(" ".repeat(4), true));
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate("x".repeat(3), true));
        assertThatIllegalArgumentException().isThrownBy(() -> PasswordPolicy.validate("x".repeat(73), true));
    }
}
