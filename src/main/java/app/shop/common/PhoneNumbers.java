package app.shop.common;

import java.util.Optional;
import java.util.regex.Pattern;

/** Cep telefonu numaraları yalnızca rakam ve {@code 5XXXXXXXXX} biçiminde saklanır. */
public final class PhoneNumbers {

    private static final Pattern MOBILE = Pattern.compile("5[0-9]{9}");

    private PhoneNumbers() {
    }

    /**
     * Kullanıcının yazdığı numarayı saklama biçimine çevirir. Boşluk, tire, parantez,
     * baştaki {@code 0}, {@code 90}, {@code +90} ve {@code 0090} kabul edilir.
     *
     * @return {@code 5XXXXXXXXX}; numara geçerli bir cep telefonu değilse boş
     */
    public static Optional<String> normalizeMobile(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String digits = input.replaceAll("[^0-9]", "");
        if (digits.length() == 14 && digits.startsWith("0090")) {
            digits = digits.substring(4);
        } else if (digits.length() == 12 && digits.startsWith("90")) {
            digits = digits.substring(2);
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        return MOBILE.matcher(digits).matches() ? Optional.of(digits) : Optional.empty();
    }

}
