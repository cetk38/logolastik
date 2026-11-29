package app.shop.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
        assertThat(PhoneNumbers.normalize(input)).contains("5321234567");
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
    void mobileOnly_rejectsEverythingElse(String input) {
        assertThat(PhoneNumbers.normalizeMobile(input)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "0212 555 66 77,     2125556677",   // sabit hat
            "(0312) 444 77 88,   3124447788",
            "+90 216 123 45 67,  2161234567",
            "0850 222 33 44,     8502223344",
            "0532 123 45 67,     5321234567" })
    void customerPhone_acceptsLandlinesToo(String input, String stored) {
        assertThat(PhoneNumbers.normalize(input)).contains(stored);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "usta",
            "212 555 66",        // eksik
            "0212 555 66 777",   // fazla
            "0112 555 66 77",    // alan kodu 1 ile başlamaz
            "0012 555 66 77",
            "444 0 123" })       // 7 haneli çağrı merkezi numarası desteklenmez
    void customerPhone_rejectsNumbersThatAreNotTenDigits(String input) {
        assertThat(PhoneNumbers.normalize(input)).isEmpty();
    }

    @Test
    void storedNumber_isShownWithLeadingZeroAndSpaces() {
        assertThat(PhoneNumbers.format("5321234567")).isEqualTo("0532 123 45 67");
        assertThat(PhoneNumbers.format("2125556677")).isEqualTo("0212 555 66 77");
        assertThat(PhoneNumbers.format(null)).isEmpty();
        // Beklenmeyen biçim bozulmadan gösterilir.
        assertThat(PhoneNumbers.format("12345")).isEqualTo("12345");
    }

    @ParameterizedTest
    @CsvSource({
            "0532 123,     532123",
            "+90 532 123,  532123",
            "0090 532 123, 532123",
            "532123,       532123",
            "123 45,       12345",
            "ahmet,        ''",
            "'',           ''" })
    void searchFragment_keepsDigitsAndDropsLeadingZero(String input, String fragment) {
        assertThat(PhoneNumbers.searchFragment(input)).isEqualTo(fragment);
    }

    @Test
    void looksLikePhone_onlyWhenThereAreNoLetters() {
        assertThat(PhoneNumbers.looksLikePhone("0532 123")).isTrue();
        assertThat(PhoneNumbers.looksLikePhone("+90 (532) 123-45.67")).isTrue();
        assertThat(PhoneNumbers.looksLikePhone("34 ABC 123")).isFalse();
        assertThat(PhoneNumbers.looksLikePhone("ahmet")).isFalse();
        assertThat(PhoneNumbers.looksLikePhone("")).isFalse();
        assertThat(PhoneNumbers.looksLikePhone(null)).isFalse();
    }

}
