package app.shop.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Para tutarları {@code BigDecimal} ve iki ondalık basamakla tutulur, ekranda Türkçe
 * biçimde gösterilir: {@code 16.800,00 TL} (nokta binlik ayracı, virgül ondalık ayracı).
 */
public final class Money {

    /** Kuruş hanesi; veritabanındaki {@code NUMERIC(12,2)} ile aynı. */
    private static final int SCALE = 2;

    /** {@code NUMERIC(12,2)} sütununa sığan en uzun tam kısım. */
    private static final int MAX_INTEGER_DIGITS = 10;

    /** Baştaki ya da sondaki para birimi: {@code TL}, {@code tl}, {@code ₺}. */
    private static final Pattern CURRENCY = Pattern.compile("^(?:TL|₺)|(?:TL|₺)$", Pattern.CASE_INSENSITIVE);

    /** Binlik ayraçlı tam kısım: {@code 16.800}, {@code 1.234.567}. Başında sıfır olmaz. */
    private static final String GROUPED = "[1-9][0-9]{0,2}(?:\\.[0-9]{3})+";

    /** Virgül varsa ondalık ayracı odur; noktalar yalnızca binlik ayracı olabilir. */
    private static final Pattern WITH_COMMA = Pattern.compile("([0-9]+|" + GROUPED + "),([0-9]{1,2})");

    private static final Pattern THOUSANDS = Pattern.compile(GROUPED);

    /** Ayraçsız tutar; sonda tek nokta ve 1-2 rakam varsa ondalık sayılır ({@code 16800.5}). */
    private static final Pattern PLAIN = Pattern.compile("([0-9]+)(?:\\.([0-9]{1,2}))?");

    private Money() {
    }

    /**
     * Kullanıcının yazdığı tutarı ayrıştırır; geçersizse boş. Sonuç her zaman 2 ondalık
     * basamaklıdır.
     *
     * <p>Boşluklar ve baştaki ya da sondaki {@code TL} / {@code ₺} yok sayılır. Virgül
     * ondalık ayracıdır ({@code 16.800,50}). Virgül yoksa üçer haneli gruplar binlik
     * ayracıdır ({@code 16.800} on altı bin sekiz yüzdür); telefon klavyesi yalnızca nokta
     * sunabildiği için sonda tek nokta ve bir ya da iki rakam ondalık sayılır
     * ({@code 16800.5}). Eksi tutar, ikiden fazla ondalık basamak ve sütuna sığmayan
     * tutar geçersizdir. Sıfır geçerlidir (ücretsiz hizmet).
     */
    public static Optional<BigDecimal> parse(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String text = CURRENCY.matcher(withoutSpaces(input)).replaceAll("");
        String integer;
        String fraction;
        Matcher withComma = WITH_COMMA.matcher(text);
        Matcher plain = PLAIN.matcher(text);
        if (withComma.matches()) {
            integer = withComma.group(1).replace(".", "");
            fraction = withComma.group(2);
        } else if (THOUSANDS.matcher(text).matches()) {
            integer = text.replace(".", "");
            fraction = "0";
        } else if (plain.matches()) {
            integer = plain.group(1);
            fraction = plain.group(2) == null ? "0" : plain.group(2);
        } else {
            return Optional.empty();
        }
        BigDecimal amount = new BigDecimal(integer + "." + fraction).setScale(SCALE, RoundingMode.UNNECESSARY);
        boolean fits = amount.precision() - amount.scale() <= MAX_INTEGER_DIGITS;
        return fits ? Optional.of(amount) : Optional.empty();
    }

    /**
     * Tutarı ekranda gösterilecek biçime çevirir: {@code 16.800,00 TL}. Her zaman iki
     * ondalık basamak yazılır; fazlası {@code HALF_UP} ile yuvarlanır. Tutar yoksa boş metin.
     */
    public static String format(BigDecimal amount) {
        return amount == null ? "" : formatPlain(amount) + " TL";
    }

    /**
     * {@link #format} gibi, ama para birimi olmadan: {@code 16.800,00}. Form alanına geri
     * yazmak için; {@link #parse} bu biçimi okur.
     */
    public static String formatPlain(BigDecimal amount) {
        if (amount == null) {
            return "";
        }
        BigDecimal rounded = amount.setScale(SCALE, RoundingMode.HALF_UP);
        // Sunucunun diline bağlı kalmamak için NumberFormat kullanılmaz, rakamlar elle dizilir.
        String digits = rounded.unscaledValue().abs().toString();
        if (digits.length() <= SCALE) {
            digits = "0".repeat(SCALE + 1 - digits.length()) + digits;
        }
        String integer = digits.substring(0, digits.length() - SCALE);
        StringBuilder result = new StringBuilder(digits.length() + 6);
        if (rounded.signum() < 0) {
            result.append('-');
        }
        for (int i = 0; i < integer.length(); i++) {
            if (i > 0 && (integer.length() - i) % 3 == 0) {
                result.append('.');
            }
            result.append(integer.charAt(i));
        }
        return result.append(',').append(digits, digits.length() - SCALE, digits.length()).toString();
    }

    /** Bölünemez boşluk ({@code U+00A0}) dahil bütün boşlukları atar. */
    private static String withoutSpaces(String input) {
        StringBuilder result = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) {
                result.append(c);
            }
        }
        return result.toString();
    }

}
