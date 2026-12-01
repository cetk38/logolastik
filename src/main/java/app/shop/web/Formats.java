package app.shop.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import app.shop.common.Money;
import app.shop.common.PhoneNumbers;
import app.shop.vehicle.Plate;

import org.springframework.stereotype.Component;

/** Şablonlarda gösterim biçimleri: {@code ${@fmt.plate(...)}}, {@code ${@fmt.money(...)}}. */
@Component("fmt")
public class Formats {

    /** Zaman damgaları {@code timestamptz} saklanır, ekranda İstanbul saatiyle gösterilir. */
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    /** {@code 34ABC123} -> {@code 34 ABC 123} */
    public String plate(String stored) {
        return Plate.format(stored);
    }

    /** {@code 5321234567} -> {@code 0532 123 45 67} */
    public String phone(String stored) {
        return PhoneNumbers.format(stored);
    }

    /** {@code 16800} -> {@code 16.800,00 TL} */
    public String money(BigDecimal amount) {
        return Money.format(amount);
    }

    /**
     * Müşteri bakiyesi: borç düz tutar ({@code 5.500,00 TL}); eksi bakiye dükkânın müşteriye
     * borcudur ve {@code 66,66 TL alacaklı} yazılır.
     */
    public String balance(BigDecimal balance) {
        if (balance == null) {
            return "";
        }
        return balance.signum() < 0 ? Money.format(balance.negate()) + " alacaklı" : Money.format(balance);
    }

    /** Yüzde, ör. KDV oranı: {@code 20.00} -> {@code %20}, {@code 18.50} -> {@code %18,5} */
    public String percent(BigDecimal rate) {
        return rate == null ? "" : "%" + rate.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    /** İstanbul saatiyle {@code 29.11.2026 14:05} */
    public String dateTime(Instant instant) {
        return instant == null ? "" : DATE_TIME.format(instant.atZone(ISTANBUL));
    }

    /** {@code 29.11.2026} */
    /** Bugün, İstanbul saatiyle: {@code 01.12.2026 Salı} (durum çubuğu). */
    public String today() {
        LocalDate today = LocalDate.now(ISTANBUL);
        return date(today) + " " + today.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL,
                java.util.Locale.forLanguageTag("tr-TR"));
    }

    public String date(LocalDate date) {
        return date == null ? "" : DATE.format(date);
    }

    /** İstanbul saatiyle gün: {@code 29.11.2026} */
    public String day(Instant instant) {
        return instant == null ? "" : date(instant.atZone(ISTANBUL).toLocalDate());
    }

    /** İstanbul saatiyle {@code 14:05} */
    public String time(Instant instant) {
        return instant == null ? "" : TIME.format(instant.atZone(ISTANBUL));
    }

    /** İşaretli adet: {@code +4}, {@code -2} */
    public String signed(int quantity) {
        return quantity > 0 ? "+" + quantity : Integer.toString(quantity);
    }

}
