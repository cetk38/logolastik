package app.shop.common;

import java.util.Locale;

/** Türkçe harfe ve büyük-küçük harfe duyarsız arama için metni sadeleştirir. */
public final class SearchText {

    private SearchText() {
    }

    /**
     * Metni küçük harfe çevirir, Türkçe harfleri sadeleştirir ve boşlukları teke indirir:
     * {@code "  Şükrü  ÇAĞLAR "} -> {@code "sukru caglar"}. Hem saklanan ada hem aranan
     * metne uygulanır; böylece "sukru" yazan "Şükrü"yü bulur.
     */
    public static String fold(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder result = new StringBuilder(text.length());
        boolean pendingSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                pendingSpace = result.length() > 0;
                continue;
            }
            if (pendingSpace) {
                result.append(' ');
                pendingSpace = false;
            }
            result.append(foldChar(c));
        }
        return result.toString();
    }

    /** {@code LIKE} kalıbında özel anlamı olan karakterleri etkisizleştirir (kaçış karakteri {@code \}). */
    public static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static char foldChar(char c) {
        return switch (c) {
            // Locale.ROOT ile "I" -> "i" olur; Türkçe "ı" ve "İ" ayrıca ele alınır.
            case 'ı', 'İ', 'I', 'î', 'Î' -> 'i';
            case 'ş', 'Ş' -> 's';
            case 'ğ', 'Ğ' -> 'g';
            case 'ü', 'Ü', 'û', 'Û' -> 'u';
            case 'ö', 'Ö' -> 'o';
            case 'ç', 'Ç' -> 'c';
            case 'â', 'Â' -> 'a';
            default -> String.valueOf(c).toLowerCase(Locale.ROOT).charAt(0);
        };
    }

}
