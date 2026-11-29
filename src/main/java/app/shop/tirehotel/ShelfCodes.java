package app.shop.tirehotel;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Raf kodu: harf, rakam, boşluk ve {@code - / .}; en çok 20 karakter, büyük harfle saklanır. */
public final class ShelfCodes {

    public static final int MAX_LENGTH = 20;

    private static final Locale TURKISH = Locale.forLanguageTag("tr");
    private static final Pattern ALLOWED = Pattern.compile("[\\p{L}\\p{N} ./-]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private ShelfCodes() {
    }

    /**
     * Yazılan raf kodunu saklama biçimine getirir: boşlukları teke indirir, Türkçe büyük harfe
     * çevirir ({@code "a 12"} -> {@code "A 12"}, {@code "iç-3"} -> {@code "İÇ-3"}). Raf kodu
     * Türkçe metin olabilir (plaka gibi değildir), bu yüzden Türkçe büyük harf kuralı kullanılır.
     *
     * @return geçersizse ya da boşsa boş
     */
    public static Optional<String> normalize(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String collapsed = SPACES.matcher(input.strip()).replaceAll(" ");
        if (collapsed.isEmpty() || !ALLOWED.matcher(collapsed).matches()) {
            return Optional.empty();
        }
        // Uzunluk büyük harfe çevrildikten sonra denetlenir: "ß" gibi harfler büyürken uzar.
        String upper = collapsed.toUpperCase(TURKISH);
        return upper.length() > MAX_LENGTH ? Optional.empty() : Optional.of(upper);
    }

    /** Aramada kullanılan biçim: yazılanın büyük harfli hâli (geçersiz karakterler olsa bile). */
    public static String searchFragment(String input) {
        return input == null ? "" : SPACES.matcher(input.strip()).replaceAll(" ").toUpperCase(TURKISH);
    }

}
