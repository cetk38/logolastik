package app.shop.common;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Telefon numaraları yalnızca rakam, baştaki {@code 0} olmadan 10 hane saklanır.
 * Giriş telefonu cep telefonudur ({@code 5XXXXXXXXX}); müşteri telefonu cep ya da
 * sabit hat olabilir.
 */
public final class PhoneNumbers {

    private static final Pattern ANY = Pattern.compile("[2-9][0-9]{9}");
    private static final Pattern MOBILE = Pattern.compile("5[0-9]{9}");

    private PhoneNumbers() {
    }

    /**
     * Kullanıcının yazdığı numarayı saklama biçimine çevirir. Boşluk, tire, parantez,
     * baştaki {@code 0}, {@code 90}, {@code +90} ve {@code 0090} kabul edilir.
     *
     * @return 10 haneli numara; numara geçerli değilse boş
     */
    public static Optional<String> normalize(String input) {
        String digits = stripPrefix(input);
        return ANY.matcher(digits).matches() ? Optional.of(digits) : Optional.empty();
    }

    /**
     * {@link #normalize} gibi, ama yalnızca cep telefonunu kabul eder.
     *
     * @return {@code 5XXXXXXXXX}; numara geçerli bir cep telefonu değilse boş
     */
    public static Optional<String> normalizeMobile(String input) {
        String digits = stripPrefix(input);
        return MOBILE.matcher(digits).matches() ? Optional.of(digits) : Optional.empty();
    }

    /** Saklanan numarayı ekranda gösterilecek biçime çevirir: {@code 0532 123 45 67}. */
    public static String format(String stored) {
        if (stored == null || !ANY.matcher(stored).matches()) {
            return stored == null ? "" : stored;
        }
        return "0" + stored.substring(0, 3) + " " + stored.substring(3, 6) + " " + stored.substring(6, 8) + " "
                + stored.substring(8);
    }

    /**
     * Arama için: yazılan metindeki rakamlar, baştaki {@code 0} ya da {@code +90} olmadan.
     * Numaranın bir parçası yazıldığında ("0532 123") saklanan numaranın içinde aramak
     * için kullanılır.
     */
    public static String searchFragment(String input) {
        String digits = digitsOf(input);
        if (input != null && input.strip().startsWith("+90")) {
            return digits.substring(2);
        }
        if (digits.startsWith("0090")) {
            return digits.substring(4);
        }
        return digits.startsWith("0") ? digits.substring(1) : digits;
    }

    /** Metin yalnızca rakam ve telefon ayraçlarından mı oluşuyor (harf yok)? */
    public static boolean looksLikePhone(String input) {
        return input != null && input.matches("[0-9+()\\s./-]+");
    }

    private static String stripPrefix(String input) {
        String digits = digitsOf(input);
        if (digits.length() == 14 && digits.startsWith("0090")) {
            return digits.substring(4);
        }
        if (digits.length() == 12 && digits.startsWith("90")) {
            return digits.substring(2);
        }
        if (digits.length() == 11 && digits.startsWith("0")) {
            return digits.substring(1);
        }
        return digits;
    }

    private static String digitsOf(String input) {
        return input == null ? "" : input.replaceAll("[^0-9]", "");
    }

}
