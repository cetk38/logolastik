package app.shop.vehicle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PlateTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "34ABC123",
            "34abc123",
            "34 ABC 123",
            "34 abc 123",
            "34-abc-123",
            "34.ABC.123",
            "  34  Abc\t123  ",
            "34/abc/123" })
    void everySpelling_becomesTheSameStoredPlate(String typed) {
        assertThat(Plate.normalize(typed)).contains("34ABC123");
    }

    @ParameterizedTest
    @CsvSource({
            "34 abi 123, 34ABI123",    // küçük i
            "34 abı 123, 34ABI123",    // noktasız ı
            "34 ABİ 123, 34ABI123",    // noktalı büyük İ
            "34 ABI 123, 34ABI123",
            "06 şğü 12,  06SGU12",
            "06 ÖÇ 345,  06OC345" })
    void turkishKeyboardLetters_becomePlateLetters(String typed, String stored) {
        assertThat(Plate.normalize(typed)).contains(stored);
    }

    @Test
    void normalization_doesNotDependOnTheServersLanguage() {
        Locale original = Locale.getDefault();
        try {
            // Türkçe yerelde "i".toUpperCase() "İ" verir; plaka bundan etkilenmemeli.
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertThat(Plate.normalize("34 abi 123")).contains("34ABI123");
            assertThat(Plate.searchFragment("abi")).isEqualTo("ABI");
        } finally {
            Locale.setDefault(original);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "B MW 1234,  BMW1234",     // yabancı plaka
            "AB-123-CD,  AB123CD",
            "34 A 12345, 34A12345",
            "cd 1234,    CD1234" })
    void foreignAndSpecialPlates_areAccepted(String typed, String stored) {
        assertThat(Plate.normalize(typed)).contains(stored);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "   ", "3", "- . -", "12345678901", "34 ABC 123 4567" })
    void tooShortOrTooLong_isRejected(String typed) {
        assertThat(Plate.normalize(typed)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "34ABC123,  34 ABC 123",
            "06T1234,   06 T 1234",
            "34A12345,  34 A 12345",
            "34AB12,    34 AB 12",
            "81ZZ999,   81 ZZ 999",
            "BMW1234,   BMW1234",      // Türk kalıbına uymuyor: olduğu gibi
            "82ABC123,  82ABC123",     // 82 diye il yok
            "00ABC123,  00ABC123",
            "34ABCD12,  34ABCD12" })   // dört harf
    void storedPlate_isShownWithSpaces_whenItIsATurkishPlate(String stored, String shown) {
        assertThat(Plate.format(stored)).isEqualTo(shown);
    }

    @Test
    void format_ofNothing_isEmpty() {
        assertThat(Plate.format(null)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "34 abc,   34ABC",
            "abc-12,   ABC12",
            "'',       ''",
            "'  ',     ''" })
    void searchFragment_cleansWithoutCheckingLength(String typed, String fragment) {
        assertThat(Plate.searchFragment(typed)).isEqualTo(fragment);
    }

}
