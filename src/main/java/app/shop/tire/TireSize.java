package app.shop.tire;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lastik ebadı: taban genişliği (mm), yanak oranı (%) ve jant çapı (inç), ör.
 * {@code 205/55 R16}. Jant çapı tek ondalık basamakla tutulur ({@code 16.0},
 * {@code 22.5}); böylece {@code NUMERIC(3,1)} sütunuyla ve {@code equals} ile uyuşur.
 *
 * @param width taban genişliği, 125-395
 * @param aspectRatio yanak oranı, 20-95
 * @param rim jant çapı, 10-26; tam sayı ya da buçuklu (17.5, 19.5, 22.5)
 */
public record TireSize(int width, int aspectRatio, BigDecimal rim) {

    private static final int MIN_WIDTH = 125;
    private static final int MAX_WIDTH = 395;
    private static final int MIN_ASPECT_RATIO = 20;
    private static final int MAX_ASPECT_RATIO = 95;
    private static final BigDecimal MIN_RIM = BigDecimal.valueOf(10);
    private static final BigDecimal MAX_RIM = BigDecimal.valueOf(26);
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    /** Sondaki {@code C} hafif ticari lastiği gösterir; ebadı değiştirmez. */
    private static final String COMMERCIAL_MARK = "\\s*C?";

    /** Bitişik yazım: {@code 2055516}, {@code 20555R16}. Yalnızca tam sayı jant. */
    private static final Pattern COMPACT = Pattern.compile(
            "([0-9]{3})([0-9]{2})(?:Z?R)?([0-9]{2})" + COMMERCIAL_MARK,
            Pattern.CASE_INSENSITIVE);

    /**
     * Ayraçlı yazım: {@code 205 55 16}, {@code 205/55 R16}, {@code 205-55-16},
     * {@code 205.55.16}, {@code 205/55 ZR16}, {@code 315/80 R22,5}. Parçalar arasında
     * boşluk, bölü, tire, nokta, virgül ya da (jantın önünde) {@code R} / {@code ZR} bulunur.
     */
    private static final Pattern SEPARATED = Pattern.compile(
            "([0-9]{3})"
                    + "(?:\\s*[/.,-]\\s*|\\s+)"
                    + "([0-9]{2})"
                    + "(?:\\s*[/.,-]\\s*(?:Z?R\\s*)?|\\s*Z?R\\s*|\\s+)"
                    + "([0-9]{2}(?:[.,][0-9])?)"
                    + COMMERCIAL_MARK,
            Pattern.CASE_INSENSITIVE);

    /**
     * @throws IllegalArgumentException genişlik, yanak oranı ya da jant çapı geçerli
     *         aralıkta değilse
     */
    public TireSize {
        if (!isValid(width, aspectRatio, rim)) {
            throw new IllegalArgumentException(
                    "Geçersiz lastik ebadı: genişlik %d, yanak %d, jant %s".formatted(width, aspectRatio, rim));
        }
        rim = rim.setScale(1, RoundingMode.UNNECESSARY);
    }

    /**
     * Metnin tamamı tek bir ebatsa ayrıştırır; değilse boş. {@code 2055516},
     * {@code 205 55 16}, {@code 205/55 R16} ve {@code 205/55r16} aynı ebadı verir.
     * Buçuklu jant yalnızca ayraçlı yazımda, nokta ya da virgülle yazılır
     * ({@code 315/80 R22.5}). Sondaki {@code C} yok sayılır.
     */
    public static Optional<TireSize> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String trimmed = text.strip();
        Matcher matcher = COMPACT.matcher(trimmed);
        if (!matcher.matches()) {
            matcher = SEPARATED.matcher(trimmed);
            if (!matcher.matches()) {
                return Optional.empty();
            }
        }
        int width = Integer.parseInt(matcher.group(1));
        int aspectRatio = Integer.parseInt(matcher.group(2));
        BigDecimal rim = new BigDecimal(matcher.group(3).replace(',', '.'));
        return isValid(width, aspectRatio, rim)
                ? Optional.of(new TireSize(width, aspectRatio, rim))
                : Optional.empty();
    }

    /** Ekranda gösterilecek biçim: {@code 205/55 R16}, {@code 315/80 R22.5}. */
    public String format() {
        return width + "/" + aspectRatio + " R" + rim.stripTrailingZeros().toPlainString();
    }

    private static boolean isValid(int width, int aspectRatio, BigDecimal rim) {
        return width >= MIN_WIDTH && width <= MAX_WIDTH
                && aspectRatio >= MIN_ASPECT_RATIO && aspectRatio <= MAX_ASPECT_RATIO
                && rim != null && rim.compareTo(MIN_RIM) >= 0 && rim.compareTo(MAX_RIM) <= 0
                && isWholeOrHalf(rim);
    }

    /** Jant çapı tam sayı ya da buçuklu mu? İki katı tam sayıysa öyledir. */
    private static boolean isWholeOrHalf(BigDecimal rim) {
        return rim.multiply(TWO).stripTrailingZeros().scale() <= 0;
    }

}
