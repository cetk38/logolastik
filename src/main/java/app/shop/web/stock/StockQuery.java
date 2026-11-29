package app.shop.web.stock;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import app.shop.common.SearchText;
import app.shop.tire.Season;
import app.shop.tire.TireSize;

/**
 * Stok arama kutusuna yazılan metnin ayrıştırılmış hali: en çok bir ebat, en çok bir
 * mevsim ve ada ya da markaya göre aranacak kelimeler. {@code 2055516 Michelin KIŞ} ->
 * ebat 205/55 R16, mevsim kış, kelimeler {@code [michelin]}.
 *
 * @param size yazılan ebat; yoksa {@code null}
 * @param season yazılan mevsim; yoksa {@code null}
 * @param seasonWord mevsimi veren kelimenin sadeleştirilmiş hâli (ör. {@code kislik},
 *        {@code 4 mevsim}); mevsim yoksa {@code null}. Ebat yazılmadıysa bu kelime ürün
 *        adında da aranır, böylece "Kışlık lastik takma" gibi bir hizmet de bulunur.
 * @param terms {@link SearchText#fold} ile sadeleştirilmiş arama kelimeleri; yoksa boş liste
 */
public record StockQuery(TireSize size, Season season, String seasonWord, List<String> terms) {

    /** Aramada kullanılan en çok kelime sayısı; fazlası yok sayılır. */
    static final int MAX_TERMS = 8;

    /** Tek kelimelik mevsim adları, {@link SearchText#fold} uygulanmış halleriyle. */
    private static final Map<String, Season> SEASON_WORDS = Map.of(
            "kis", Season.WINTER,
            "kislik", Season.WINTER,
            "yaz", Season.SUMMER,
            "yazlik", Season.SUMMER,
            "4mevsim", Season.ALL_SEASON,
            "dortmevsim", Season.ALL_SEASON);

    /** İki kelimelik yazım: "4 mevsim", "dört mevsim". */
    private static final Set<String> FOUR = Set.of("4", "dort");
    private static final String SEASONS = "mevsim";

    /**
     * Bir ebadın en dağınık yazımındaki harf-rakam öbeği sayısı:
     * {@code 315 / 80 / ZR 22,5 C} -> 315, 80, ZR, 22, 5, C.
     */
    private static final int MAX_SIZE_CHUNKS = 6;

    public StockQuery {
        terms = terms == null ? List.of() : List.copyOf(terms);
    }

    /** Mevsim kelimesi olmayan sorgu. */
    public StockQuery(TireSize size, Season season, List<String> terms) {
        this(size, season, null, terms);
    }

    /**
     * Arama metnini ayrıştırır. size ve season yoksa null; terms hiç yoksa boş liste.
     *
     * <p>Ebat metnin neresinde olursa olsun {@link TireSize#parse}'ın tanıdığı bütün
     * yazımlarla bulunur ({@code 205 55 16 kış}, {@code michelin 205/55 R16}); başka bir
     * harfe ya da rakama bitişikse ebat sayılmaz. Kalan kelimelerden ilk mevsim adı
     * mevsimi verir, öbür mevsim adları atılır; geri kalanlar arama kelimesidir.
     */
    public static StockQuery parse(String text) {
        if (text == null || text.isBlank()) {
            return new StockQuery(null, null, null, List.of());
        }
        Optional<SizeMatch> match = findSize(text);
        String rest = match.map(found -> text.substring(0, found.start()) + " " + text.substring(found.end()))
                .orElse(text);

        List<String> words = wordsOf(rest);
        Season season = null;
        String seasonWord = null;
        Set<String> terms = new LinkedHashSet<>();
        for (int i = 0; i < words.size(); i++) {
            String word = words.get(i);
            Season found = SEASON_WORDS.get(word);
            if (found == null && FOUR.contains(word) && i + 1 < words.size() && SEASONS.equals(words.get(i + 1))) {
                found = Season.ALL_SEASON;
                word = word + " " + SEASONS;
                i++;
            }
            if (found == null) {
                terms.add(word);
            } else if (season == null) {
                season = found;
                seasonWord = word;
            }
        }
        List<String> limited = terms.stream().limit(MAX_TERMS).toList();
        return new StockQuery(match.map(SizeMatch::size).orElse(null), season, seasonWord, limited);
    }

    /** Hiçbir ölçüt yok mu? */
    public boolean isEmpty() {
        return size == null && season == null && terms.isEmpty();
    }

    /** Metinde bulunan ebat ve metindeki yeri ({@code end} dahil değil). */
    private record SizeMatch(TireSize size, int start, int end) {
    }

    /**
     * Metindeki ilk ebadı bulur; aynı yerden başlayan birden çok yazım varsa en uzununu
     * seçer ({@code 315/80 R22,5} içinde {@code 315/80 R22} değil).
     *
     * <p>Ebat bir harfe ya da rakama bitişik olamayacağı için yalnızca harf-rakam
     * öbeklerinin sınırlarında başlayıp bitebilir; adaylar bu sınırlardan üretilir ve
     * {@link TireSize#parse} ile sınanır.
     */
    private static Optional<SizeMatch> findSize(String text) {
        List<int[]> chunks = alphanumericChunks(text);
        for (int first = 0; first < chunks.size(); first++) {
            int start = chunks.get(first)[0];
            char initial = text.charAt(start);
            if (initial < '0' || initial > '9') {
                continue;
            }
            int last = Math.min(first + MAX_SIZE_CHUNKS, chunks.size()) - 1;
            for (; last >= first; last--) {
                int end = chunks.get(last)[1];
                Optional<TireSize> size = TireSize.parse(text.substring(start, end));
                if (size.isPresent()) {
                    return Optional.of(new SizeMatch(size.get(), start, end));
                }
            }
        }
        return Optional.empty();
    }

    /** Art arda gelen harf ve rakamlardan oluşan öbeklerin başlangıç ve bitiş yerleri. */
    private static List<int[]> alphanumericChunks(String text) {
        List<int[]> chunks = new ArrayList<>();
        int start = -1;
        for (int i = 0; i <= text.length(); i++) {
            boolean inside = i < text.length() && Character.isLetterOrDigit(text.charAt(i));
            if (inside && start < 0) {
                start = i;
            } else if (!inside && start >= 0) {
                chunks.add(new int[] { start, i });
                start = -1;
            }
        }
        return chunks;
    }

    /**
     * Metni sadeleştirip kelimelere böler. Kelimenin başındaki ve sonundaki noktalama
     * atılır ({@code "michelin,"} -> {@code "michelin"}); geriye bir şey kalmıyorsa kelime
     * sayılmaz.
     */
    private static List<String> wordsOf(String text) {
        List<String> words = new ArrayList<>();
        for (String raw : SearchText.fold(text).split(" ")) {
            int start = 0;
            int end = raw.length();
            while (start < end && !Character.isLetterOrDigit(raw.charAt(start))) {
                start++;
            }
            while (end > start && !Character.isLetterOrDigit(raw.charAt(end - 1))) {
                end--;
            }
            if (start < end) {
                words.add(raw.substring(start, end));
            }
        }
        return words;
    }

}
