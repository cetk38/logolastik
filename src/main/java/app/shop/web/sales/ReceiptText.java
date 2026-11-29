package app.shop.web.sales;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import app.shop.common.Money;
import app.shop.vehicle.Plate;

/**
 * Satış fişinin düz metin özeti; WhatsApp'ta paylaşılır. API kullanılmaz: bağlantı
 * WhatsApp'ı metin yazılmış olarak açar, gönderen kullanıcıdır. WhatsApp
 * {@code *metin*} yazımını kalın gösterir.
 */
public final class ReceiptText {

    /** Zaman damgaları {@code timestamptz} saklanır, fişte İstanbul saatiyle gösterilir. */
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    /** Sunucunun diline bağlı kalmamak için yerel açıkça verilir. */
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.ROOT);

    /** Saklama biçiminde cep telefonu; WhatsApp yalnızca cep numarasına açılır. */
    private static final Pattern MOBILE = Pattern.compile("5[0-9]{9}");

    private static final String WHATSAPP = "https://wa.me/";

    /** Türkiye'nin ülke kodu; {@code wa.me} numarayı uluslararası biçimde ister. */
    private static final String COUNTRY_CODE = "90";

    /**
     * Fişteki bir satır.
     *
     * @param description ürün ya da hizmet adı
     * @param quantity adet
     * @param lineTotalGross satırın KDV dahil tutarı
     */
    public record Line(String description, int quantity, BigDecimal lineTotalGross) {

        public Line {
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(lineTotalGross, "lineTotalGross");
        }

    }

    /**
     * Fişte yazılacak bilgiler. Yalnızca {@code customerName} ve {@code plate} boş
     * ({@code null}) olabilir.
     *
     * @param shopName dükkânın adı
     * @param saleNo satış numarası
     * @param createdAt satışın zamanı
     * @param customerName müşteri adı ya da null (perakende satış)
     * @param plate saklama biçiminde plaka ("34ABC123") ya da null
     * @param lines satırlar, fişte yazılacağı sırada
     * @param totalGross KDV dahil toplam
     * @param totalVat toplamın içindeki KDV
     * @param paymentLabel "Nakit", "Kart", "Havale" ya da "Veresiye"
     * @param paid satış anında alınan tutar (0 olabilir)
     * @param cancelled satış iptal edilmiş mi
     */
    public record Receipt(String shopName, long saleNo, Instant createdAt, String customerName, String plate,
            List<Line> lines, BigDecimal totalGross, BigDecimal totalVat, String paymentLabel, BigDecimal paid,
            boolean cancelled) {

        public Receipt {
            Objects.requireNonNull(shopName, "shopName");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(totalGross, "totalGross");
            Objects.requireNonNull(totalVat, "totalVat");
            Objects.requireNonNull(paymentLabel, "paymentLabel");
            Objects.requireNonNull(paid, "paid");
            lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        }

    }

    private ReceiptText() {
    }

    /**
     * Fişin metni; satırlar {@code \n} ile ayrılır, sonda satır sonu yoktur:
     *
     * <pre>
     * *Örnek Lastik A*
     * Satış no: 12
     * Tarih: 29.11.2026 14:05
     * Müşteri: Hasan Öztürk (34 ABC 123)
     *
     * 2 x Lassa Snoways 4 205/55 R16 91H = 6.500,00 TL
     * 1 x Balans ayarı = 150,00 TL
     *
     * Toplam (KDV dahil): 6.650,00 TL
     * KDV: 1.108,33 TL
     * Ödeme: Nakit
     *
     * Bilgi fişidir, mali belge değildir.
     * </pre>
     *
     * <p>Müşteri yoksa yalnızca plaka yazılır ({@code Plaka: 34 ABC 123}); ikisi de yoksa
     * satır hiç yazılmaz. Alınan tutar toplamdan azsa (veresiye) ödeme satırının altına
     * {@code Alınan:} (yalnızca bir şey alındıysa) ve {@code Kalan:} satırları eklenir.
     * İptal edilmiş satışta dükkân adının altına {@code *İPTAL EDİLDİ*} yazılır.
     */
    public static String text(Receipt receipt) {
        List<String> rows = new ArrayList<>();
        rows.add("*" + receipt.shopName() + "*");
        if (receipt.cancelled()) {
            rows.add("*İPTAL EDİLDİ*");
        }
        rows.add("Satış no: " + receipt.saleNo());
        rows.add("Tarih: " + DATE_TIME.format(receipt.createdAt().atZone(ISTANBUL)));
        String customer = customerRow(receipt.customerName(), receipt.plate());
        if (customer != null) {
            rows.add(customer);
        }
        rows.add("");
        for (Line line : receipt.lines()) {
            rows.add(line.quantity() + " x " + line.description() + " = " + Money.format(line.lineTotalGross()));
        }
        if (!receipt.lines().isEmpty()) {
            rows.add("");
        }
        rows.add("Toplam (KDV dahil): " + Money.format(receipt.totalGross()));
        rows.add("KDV: " + Money.format(receipt.totalVat()));
        rows.add("Ödeme: " + receipt.paymentLabel());
        if (receipt.paid().compareTo(receipt.totalGross()) < 0) {
            if (receipt.paid().signum() > 0) {
                rows.add("Alınan: " + Money.format(receipt.paid()));
            }
            rows.add("Kalan: " + Money.format(receipt.totalGross().subtract(receipt.paid())));
        }
        rows.add("");
        rows.add("Bilgi fişidir, mali belge değildir.");
        return String.join("\n", rows);
    }

    /**
     * Fiş metni yazılmış olarak WhatsApp'ı açan bağlantı. Müşterinin cep telefonu varsa
     * doğrudan onunla yazışma açılır ({@code https://wa.me/905321234567?text=...}); yoksa
     * ya da numara sabit hatsa kişiyi kullanıcı seçer ({@code https://wa.me/?text=...}).
     * Metin UTF-8 yüzde kodlamasıyla yazılır: boşluk {@code %20}, satır sonu {@code %0A}.
     *
     * @param customerPhone saklama biçiminde telefon ("5321234567") ya da null
     */
    public static String whatsappUrl(Receipt receipt, String customerPhone) {
        boolean mobile = customerPhone != null && MOBILE.matcher(customerPhone).matches();
        return WHATSAPP + (mobile ? COUNTRY_CODE + customerPhone : "") + "?text=" + encode(text(receipt));
    }

    /** Müşteri satırı; ne ad ne plaka varsa {@code null}. */
    private static String customerRow(String customerName, String plate) {
        boolean hasName = customerName != null && !customerName.isBlank();
        boolean hasPlate = plate != null && !plate.isBlank();
        if (hasName && hasPlate) {
            return "Müşteri: " + customerName + " (" + Plate.format(plate) + ")";
        }
        if (hasName) {
            return "Müşteri: " + customerName;
        }
        return hasPlate ? "Plaka: " + Plate.format(plate) : null;
    }

    private static String encode(String text) {
        // URLEncoder form kodlaması yapar ve boşluğu "+" yazar; bağlantıda "+" artı olarak
        // okunabileceği için %20'ye çevrilir. Metindeki gerçek artılar bu noktada %2B'dir.
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

}
