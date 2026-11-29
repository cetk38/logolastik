package app.shop.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumbersTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "5321234567",
            "05321234567",
            "0532 123 45 67",
            "0 (532) 123-45-67",
            "905321234567",
            "+90 532 123 45 67",
            "00905321234567",
            "  532 123 4567  " })
    void commonSpellings_becomeTenDigitsStartingWithFive(String input) {
        assertThat(PhoneNumbers.normalizeMobile(input)).contains("5321234567");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "   ",
            "usta",
            "532123456",        // bir rakam eksik
            "53212345678",      // bir rakam fazla
            "02121234567",      // sabit hat
            "4321234567",       // 5 ile başlamıyor
            "9053212345678",    // ülke kodundan sonra fazla rakam
            "015321234567" })   // baştaki 0 ülke kodu değil
    void anythingElse_isRejected(String input) {
        assertThat(PhoneNumbers.normalizeMobile(input)).isEmpty();
    }

}
