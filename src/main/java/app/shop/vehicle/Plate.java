package app.shop.vehicle;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plaka boşluksuz ve büyük harf saklanır ({@code 34ABC123}), ekranda
 * {@code 34 ABC 123} gösterilir.
 */
public final class Plate {

    public static final int MIN_LENGTH = 2;
    public static final int MAX_LENGTH = 10;

    /** İl kodu (01-81), 1-3 harf, 2-5 rakam. */
    private static final Pattern TURKISH = Pattern.compile("(0[1-9]|[1-7][0-9]|8[01])([A-Z]{1,3})([0-9]{2,5})");

    private Plate() {
    }

    /**
     * Kullanıcının yazdığı plakayı saklama biçimine çevirir. Boşluk, tire ve nokta gibi
     * ayraçlar atılır; harfler büyütülür. Türkçe klavyeden gelen harfler plakada
     * kullanılan karşılıklarına çevrilir (ı, i, İ -> I; ş -> S ...).
     *
     * <p>Yabancı ve özel plakalar da girilebilsin diye Türk plaka kalıbı zorunlu değildir.
     *
     * @return saklama biçimi; 2-10 harf ya da rakam kalmıyorsa boş
     */
    public static Optional<String> normalize(String input) {
        String cleaned = clean(input);
        boolean valid = cleaned.length() >= MIN_LENGTH && cleaned.length() <= MAX_LENGTH;
        return valid ? Optional.of(cleaned) : Optional.empty();
    }

    /**
     * Arama için: geçerlilik aramadan yalnızca temizler. Plakanın bir parçası
     * ("34 abc", "abc12") yazıldığında içinde arama yapmak için kullanılır.
     */
    public static String searchFragment(String input) {
        return clean(input);
    }

    /** Saklanan plakayı ekranda gösterilecek biçime çevirir. Türk kalıbına uymayan plaka olduğu gibi kalır. */
    public static String format(String stored) {
        if (stored == null) {
            return "";
        }
        Matcher matcher = TURKISH.matcher(stored);
        if (!matcher.matches()) {
            return stored;
        }
        return matcher.group(1) + " " + matcher.group(2) + " " + matcher.group(3);
    }

    private static String clean(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder result = new StringBuilder(input.length());
        // Locale.ROOT: Türkçe yerelde "i" büyütülünce "İ" olur ve plaka bozulur.
        for (char c : input.toUpperCase(Locale.ROOT).toCharArray()) {
            char mapped = switch (c) {
                case 'İ', 'ı' -> 'I';
                case 'Ş' -> 'S';
                case 'Ğ' -> 'G';
                case 'Ü' -> 'U';
                case 'Ö' -> 'O';
                case 'Ç' -> 'C';
                default -> c;
            };
            if ((mapped >= 'A' && mapped <= 'Z') || (mapped >= '0' && mapped <= '9')) {
                result.append(mapped);
            }
        }
        return result.toString();
    }

}
