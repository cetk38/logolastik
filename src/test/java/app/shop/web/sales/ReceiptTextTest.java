package app.shop.web.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import app.shop.web.sales.ReceiptText.Line;
import app.shop.web.sales.ReceiptText.Receipt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ReceiptTextTest {

    /** İstanbul saatiyle 29.11.2026 14:05 */
    private static final Instant CREATED_AT = Instant.parse("2026-11-29T11:05:00Z");

    private static final List<Line> LINES = List.of(
            new Line("Lassa Snoways 4 205/55 R16 91H", 2, new BigDecimal("6500.00")),
            new Line("Balans ayarı", 1, new BigDecimal("150.00")));

    private static final String TOTAL = "6650.00";

    private static final String WITH_NAME_AND_PLATE = """
            *Örnek Lastik A*
            Satış no: 12
            Tarih: 29.11.2026 14:05
            Müşteri: Hasan Öztürk (34 ABC 123)

            2 x Lassa Snoways 4 205/55 R16 91H = 6.500,00 TL
            1 x Balans ayarı = 150,00 TL

            Toplam (KDV dahil): 6.650,00 TL
            KDV: 1.108,33 TL
            Ödeme: Nakit

            Bilgi fişidir, mali belge değildir.""";

    @Test
    void receiptOfACashSale_isWrittenExactlyAsAgreed() {
        String text = ReceiptText.text(cashSale("Hasan Öztürk", "34ABC123"));

        assertThat(text).isEqualTo(WITH_NAME_AND_PLATE);
        assertThat(text).doesNotEndWith("\n").doesNotContain("\r");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            "Hasan Öztürk | 34ABC123 | Müşteri: Hasan Öztürk (34 ABC 123)",
            "Hasan Öztürk | -        | Müşteri: Hasan Öztürk",
            "Hasan Öztürk | ''       | Müşteri: Hasan Öztürk",
            "-            | 34ABC123 | Plaka: 34 ABC 123",
            "'  '         | 34ABC123 | Plaka: 34 ABC 123",
            "Hasan Öztürk | B1234XY  | Müşteri: Hasan Öztürk (B1234XY)",       // yabancı plaka olduğu gibi kalır
            "-            | 06A1234  | Plaka: 06 A 1234" })
    void customerRow_showsNameAndPlate_orWhicheverIsKnown(String customerName, String plate, String row) {
        String text = ReceiptText.text(cashSale(customerName, plate));

        assertThat(text).isEqualTo(WITH_NAME_AND_PLATE.replace("Müşteri: Hasan Öztürk (34 ABC 123)", row));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            "-   | -",
            "''  | ''",
            "' ' | -" })
    void withoutCustomerAndPlate_theRowIsLeftOutWithoutAGap(String customerName, String plate) {
        String text = ReceiptText.text(cashSale(customerName, plate));

        assertThat(text).isEqualTo("""
                *Örnek Lastik A*
                Satış no: 12
                Tarih: 29.11.2026 14:05

                2 x Lassa Snoways 4 205/55 R16 91H = 6.500,00 TL
                1 x Balans ayarı = 150,00 TL

                Toplam (KDV dahil): 6.650,00 TL
                KDV: 1.108,33 TL
                Ödeme: Nakit

                Bilgi fişidir, mali belge değildir.""");
    }

    @Test
    void creditSaleWithADownPayment_showsWhatWasTakenAndWhatRemains() {
        String text = ReceiptText.text(sale("Hasan Öztürk", "34ABC123", "Veresiye", "1000.00", false));

        assertThat(text).isEqualTo("""
                *Örnek Lastik A*
                Satış no: 12
                Tarih: 29.11.2026 14:05
                Müşteri: Hasan Öztürk (34 ABC 123)

                2 x Lassa Snoways 4 205/55 R16 91H = 6.500,00 TL
                1 x Balans ayarı = 150,00 TL

                Toplam (KDV dahil): 6.650,00 TL
                KDV: 1.108,33 TL
                Ödeme: Veresiye
                Alınan: 1.000,00 TL
                Kalan: 5.650,00 TL

                Bilgi fişidir, mali belge değildir.""");
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "0.00" })
    void creditSaleWithoutAnyPayment_showsOnlyWhatRemains(String paid) {
        String text = ReceiptText.text(sale("Hasan Öztürk", "34ABC123", "Veresiye", paid, false));

        assertThat(text).isEqualTo(WITH_NAME_AND_PLATE.replace("Ödeme: Nakit", "Ödeme: Veresiye\nKalan: 6.650,00 TL"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0.01    | Alınan: 0,01 TL     | Kalan: 6.649,99 TL",
            "6649.99 | Alınan: 6.649,99 TL | Kalan: 0,01 TL",
            "3325    | Alınan: 3.325,00 TL | Kalan: 3.325,00 TL" })
    void remainingAmount_isTotalMinusPaid(String paid, String takenRow, String remainingRow) {
        String text = ReceiptText.text(sale("Hasan Öztürk", "34ABC123", "Kart", paid, false));

        assertThat(text).isEqualTo(
                WITH_NAME_AND_PLATE.replace("Ödeme: Nakit", "Ödeme: Kart\n" + takenRow + "\n" + remainingRow));
    }

    /** Karşılaştırma tutara göredir, basamak sayısına göre değil: 6650 ile 6650.00 aynıdır. */
    @ParameterizedTest
    @ValueSource(strings = { "6650.00", "6650", "6650.000", "7000.00" })
    void fullyPaidSale_hasNoTakenOrRemainingRows(String paid) {
        String text = ReceiptText.text(sale("Hasan Öztürk", "34ABC123", "Nakit", paid, false));

        assertThat(text).isEqualTo(WITH_NAME_AND_PLATE).doesNotContain("Alınan").doesNotContain("Kalan");
    }

    @ParameterizedTest
    @ValueSource(strings = { "Nakit", "Kart", "Havale", "Veresiye" })
    void paymentLabel_isWrittenAsGiven(String paymentLabel) {
        String text = ReceiptText.text(sale("Hasan Öztürk", "34ABC123", paymentLabel, TOTAL, false));

        assertThat(text).isEqualTo(WITH_NAME_AND_PLATE.replace("Ödeme: Nakit", "Ödeme: " + paymentLabel));
    }

    @Test
    void cancelledSale_isMarkedRightUnderTheShopName() {
        String text = ReceiptText.text(sale("Hasan Öztürk", "34ABC123", "Nakit", TOTAL, true));

        assertThat(text).isEqualTo(
                WITH_NAME_AND_PLATE.replace("*Örnek Lastik A*\n", "*Örnek Lastik A*\n*İPTAL EDİLDİ*\n"));
        assertThat(text).startsWith("*Örnek Lastik A*\n*İPTAL EDİLDİ*\nSatış no: 12\n");
    }

    @Test
    void cancelledCreditSaleWithoutCustomer_combinesTheVariations() {
        String text = ReceiptText.text(sale(null, null, "Veresiye", "1000.00", true));

        assertThat(text).isEqualTo("""
                *Örnek Lastik A*
                *İPTAL EDİLDİ*
                Satış no: 12
                Tarih: 29.11.2026 14:05

                2 x Lassa Snoways 4 205/55 R16 91H = 6.500,00 TL
                1 x Balans ayarı = 150,00 TL

                Toplam (KDV dahil): 6.650,00 TL
                KDV: 1.108,33 TL
                Ödeme: Veresiye
                Alınan: 1.000,00 TL
                Kalan: 5.650,00 TL

                Bilgi fişidir, mali belge değildir.""");
    }

    @Test
    void singleLineSale_withALargeSaleNumber() {
        Receipt receipt = new Receipt("Öz Çağlar Oto Lastik", 1234567L, CREATED_AT, null, "34ABC123",
                List.of(new Line("Rot balans", 1, new BigDecimal("0.00"))), new BigDecimal("0.00"),
                new BigDecimal("0.00"), "Nakit", new BigDecimal("0.00"), false);

        assertThat(ReceiptText.text(receipt)).isEqualTo("""
                *Öz Çağlar Oto Lastik*
                Satış no: 1234567
                Tarih: 29.11.2026 14:05
                Plaka: 34 ABC 123

                1 x Rot balans = 0,00 TL

                Toplam (KDV dahil): 0,00 TL
                KDV: 0,00 TL
                Ödeme: Nakit

                Bilgi fişidir, mali belge değildir.""");
    }

    @ParameterizedTest
    @ValueSource(strings = { "UTC", "America/New_York", "Europe/Istanbul", "Asia/Tokyo" })
    void date_isShownInIstanbulTime_whateverTheServersTimeZone(String zone) {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));

            assertThat(ReceiptText.text(cashSale("Hasan Öztürk", "34ABC123"))).isEqualTo(WITH_NAME_AND_PLATE);
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "2026-11-29T11:05:00Z,   29.11.2026 14:05",
            "2026-12-31T21:30:00Z,   01.01.2027 00:30",     // gün ve yıl İstanbul'a göre döner
            "2026-03-05T06:07:59Z,   05.03.2026 09:07",     // baştaki sıfırlar yazılır, saniye yazılmaz
            "2026-07-15T20:59:00Z,   15.07.2026 23:59" })   // yaz saati yok: yıl boyu UTC+3
    void date_isWrittenAsDayMonthYearHourMinute(String instant, String shown) {
        Receipt receipt = new Receipt("Örnek Lastik A", 12, Instant.parse(instant), null, null, LINES,
                new BigDecimal(TOTAL), new BigDecimal("1108.33"), "Nakit", new BigDecimal(TOTAL), false);

        assertThat(ReceiptText.text(receipt)).contains("\nSatış no: 12\nTarih: " + shown + "\n\n");
    }

    @Test
    void text_doesNotDependOnTheServersLanguage() {
        Locale original = Locale.getDefault();
        try {
            for (String tag : new String[] { "en-US", "tr-TR", "de-DE", "ar-SA-u-nu-arab" }) {
                Locale.setDefault(Locale.forLanguageTag(tag));

                assertThat(ReceiptText.text(cashSale("Hasan Öztürk", "34ABC123"))).isEqualTo(WITH_NAME_AND_PLATE);
            }
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    void mobilePhone_opensTheChatWithTheCustomer() {
        String url = ReceiptText.whatsappUrl(cashSale("Hasan Öztürk", "34ABC123"), "5321234567");

        // Yıldızlar kodlanmadan kalır; WhatsApp bunları kalın yazı işareti olarak okur.
        assertThat(url).startsWith("https://wa.me/905321234567?text=*%C3%96rnek%20Lastik%20A*%0A");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "2125550000",           // sabit hat
            "8502220000",
            "05321234567",          // saklama biçiminde değil
            "905321234567",
            "+905321234567",
            "532123456",            // dokuz hane
            "53212345678",
            "532 123 45 67" })
    void landlineOrMissingPhone_opensWhatsappWithoutARecipient(String customerPhone) {
        String url = ReceiptText.whatsappUrl(cashSale("Hasan Öztürk", "34ABC123"), customerPhone);

        assertThat(url).startsWith("https://wa.me/?text=*%C3%96rnek%20Lastik%20A*%0A");
    }

    @Test
    void urlText_isPercentEncodedAsUtf8_withoutPlusSigns() {
        String url = ReceiptText.whatsappUrl(cashSale("Hasan Öztürk", "34ABC123"), "5321234567");

        assertThat(url).doesNotContain("+").doesNotContain(" ").doesNotContain("\n");
        assertThat(url).matches("[\\x21-\\x7E]+");
        // Satış no: 12 / Müşteri: Hasan Öztürk (34 ABC 123)
        assertThat(url).contains("%0ASat%C4%B1%C5%9F%20no%3A%2012%0A");
        assertThat(url).contains("%0AM%C3%BC%C5%9Fteri%3A%20Hasan%20%C3%96zt%C3%BCrk%20%2834%20ABC%20123%29%0A%0A");
        assertThat(url).contains("%20%3D%206.500%2C00%20TL%0A");
        assertThat(url).endsWith("%0A%0ABilgi%20fi%C5%9Fidir%2C%20mali%20belge%20de%C4%9Fildir.");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "5321234567", "2125550000" })
    void decodingTheUrlText_givesBackTheReceiptText(String customerPhone) {
        for (Receipt receipt : List.of(
                cashSale("Hasan Öztürk", "34ABC123"),
                cashSale(null, null),
                sale("Şükrü Çağlar", "06A1234", "Veresiye", "1000.00", false),
                sale("Hasan Öztürk", null, "Veresiye", "0.00", true))) {
            String url = ReceiptText.whatsappUrl(receipt, customerPhone);

            assertThat(textParameterOf(url)).isEqualTo(ReceiptText.text(receipt));
        }
    }

    /** Ürün adındaki artı, ve işareti, yüzde gibi karakterler bağlantıyı bozmaz. */
    @Test
    void specialCharactersInNames_surviveTheUrl() {
        Receipt receipt = new Receipt("A+B Lastik & Jant", 7, CREATED_AT, "Ali #1 / %5 =?", "34ABC123",
                List.of(new Line("Jant 7J+ %10 & \"özel\" ~ 100% <b>", 1, new BigDecimal("150.00"))),
                new BigDecimal("150.00"), new BigDecimal("25.00"), "Nakit", new BigDecimal("150.00"), false);

        String url = ReceiptText.whatsappUrl(receipt, "5321234567");
        String query = url.substring(url.indexOf('?') + 1);

        assertThat(query).startsWith("text=").doesNotContain("+", "&", "#", "\"", "<", ">", " ");
        assertThat(query.substring("text=".length())).doesNotContain("=", "?", "/");
        assertThat(query).contains("A%2BB%20Lastik%20%26%20Jant").contains("7J%2B%20%2510%20%26%20");
        assertThat(textParameterOf(url)).isEqualTo(ReceiptText.text(receipt));
    }

    @Test
    void linesOfTheReceipt_cannotBeChangedAfterwards() {
        List<Line> lines = new ArrayList<>(LINES);
        Receipt receipt = new Receipt("Örnek Lastik A", 12, CREATED_AT, "Hasan Öztürk", "34ABC123", lines,
                new BigDecimal(TOTAL), new BigDecimal("1108.33"), "Nakit", new BigDecimal(TOTAL), false);

        lines.add(new Line("Sonradan eklendi", 1, new BigDecimal("1.00")));

        assertThat(ReceiptText.text(receipt)).isEqualTo(WITH_NAME_AND_PLATE);
        assertThatThrownBy(() -> receipt.lines().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void onlyCustomerNameAndPlate_mayBeMissing() {
        BigDecimal total = new BigDecimal(TOTAL);
        BigDecimal vat = new BigDecimal("1108.33");

        assertThatThrownBy(() -> new Receipt(null, 12, CREATED_AT, null, null, LINES, total, vat, "Nakit", total, false))
                .isInstanceOf(NullPointerException.class).hasMessage("shopName");
        assertThatThrownBy(() -> new Receipt("A", 12, null, null, null, LINES, total, vat, "Nakit", total, false))
                .isInstanceOf(NullPointerException.class).hasMessage("createdAt");
        assertThatThrownBy(() -> new Receipt("A", 12, CREATED_AT, null, null, null, total, vat, "Nakit", total, false))
                .isInstanceOf(NullPointerException.class).hasMessage("lines");
        assertThatThrownBy(() -> new Receipt("A", 12, CREATED_AT, null, null, LINES, null, vat, "Nakit", total, false))
                .isInstanceOf(NullPointerException.class).hasMessage("totalGross");
        assertThatThrownBy(() -> new Receipt("A", 12, CREATED_AT, null, null, LINES, total, null, "Nakit", total, false))
                .isInstanceOf(NullPointerException.class).hasMessage("totalVat");
        assertThatThrownBy(() -> new Receipt("A", 12, CREATED_AT, null, null, LINES, total, vat, null, total, false))
                .isInstanceOf(NullPointerException.class).hasMessage("paymentLabel");
        assertThatThrownBy(() -> new Receipt("A", 12, CREATED_AT, null, null, LINES, total, vat, "Nakit", null, false))
                .isInstanceOf(NullPointerException.class).hasMessage("paid");
        assertThatThrownBy(() -> new Line(null, 1, total))
                .isInstanceOf(NullPointerException.class).hasMessage("description");
        assertThatThrownBy(() -> new Line("Balans ayarı", 1, null))
                .isInstanceOf(NullPointerException.class).hasMessage("lineTotalGross");
    }

    private static Receipt cashSale(String customerName, String plate) {
        return sale(customerName, plate, "Nakit", TOTAL, false);
    }

    private static Receipt sale(String customerName, String plate, String paymentLabel, String paid,
            boolean cancelled) {
        return new Receipt("Örnek Lastik A", 12, CREATED_AT, customerName, plate, LINES, new BigDecimal(TOTAL),
                new BigDecimal("1108.33"), paymentLabel, new BigDecimal(paid), cancelled);
    }

    private static String textParameterOf(String url) {
        String marker = "?text=";
        return URLDecoder.decode(url.substring(url.indexOf(marker) + marker.length()), StandardCharsets.UTF_8);
    }

}
