package app.shop.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import app.shop.payment.PaymentMethod;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gün sonu ve ana ekran özeti. Gün sınırları İstanbul saatine göredir. Rapor "olay günü"
 * mantığıyla hesaplanır (bkz. {@link DayReport}).
 */
@Service
public class DailyReportService {

    /** Gün sınırları İstanbul saatine göredir. */
    public static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    // Düz SQL değil JPQL: Hibernate sale ve payment tablolarına tenant_id koşulunu kendisi ekler.
    private static final String SALES_CREATED = """
            select count(s), coalesce(sum(s.totalGross), 0) from Sale s
            where s.createdAt >= :from and s.createdAt < :to
            """;
    private static final String SALES_CANCELLED = """
            select count(s), coalesce(sum(s.totalGross), 0) from Sale s
            where s.cancelledAt >= :from and s.cancelledAt < :to
            """;
    /** O gün kaydedilen satışlarla alınan para (satış anında yazılır; sonradan iptal edilse de). */
    private static final String PAID_WITH_SALES_CREATED = """
            select coalesce(sum(p.amount), 0) from Payment p
            where p.saleId in (select s.id from Sale s where s.createdAt >= :from and s.createdAt < :to)
            """;
    /** Tedarikçilere ödenen ({@code paidAt}) ya da o gün iptal edilen ({@code cancelledAt}) para. */
    private static final String SUPPLIER_PAYMENTS_BY_METHOD = """
            select sp.method, coalesce(sum(sp.amount), 0) from SupplierPayment sp
            where sp.%1$s >= :from and sp.%1$s < :to
            group by sp.method
            """;
    private static final String PAYMENTS_BY_METHOD = """
            select p.method, coalesce(sum(p.amount), 0) from Payment p
            where p.%1$s >= :from and p.%1$s < :to and p.saleId is %2$s
            group by p.method
            """;

    private final EntityManager entityManager;

    DailyReportService(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /**
     * Verilen günün raporu. Okumalar tek anlık görüntüden yapılır ({@code REPEATABLE READ}):
     * rapor okunurken araya giren bir kayıt kalemlerden yalnızca birine yansımaz.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DayReport forDay(LocalDate day) {
        Instant from = day.atStartOfDay(ISTANBUL).toInstant();
        Instant to = day.plusDays(1).atStartOfDay(ISTANBUL).toInstant();

        Object[] created = single(SALES_CREATED, from, to);
        Object[] cancelled = single(SALES_CANCELLED, from, to);
        BigDecimal salesTotal = money(created[1]);
        BigDecimal paidWithTheseSales = money(entityManager.createQuery(PAID_WITH_SALES_CREATED)
                .setParameter("from", from).setParameter("to", to).getSingleResult());

        return new DayReport(day, count(created[0]), salesTotal,
                byMethod("paidAt", "not null", from, to),
                byMethod("paidAt", "null", from, to),
                salesTotal.subtract(paidWithTheseSales),
                count(cancelled[0]), money(cancelled[1]),
                byMethod("cancelledAt", "not null", from, to),
                byMethod("cancelledAt", "null", from, to),
                supplierPayments("paidAt", from, to),
                supplierPayments("cancelledAt", from, to));
    }

    /** Bugünün (İstanbul saatiyle) raporu; ana ekran özeti. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DayReport today() {
        return forDay(LocalDate.now(ISTANBUL));
    }

    private Object[] single(String jpql, Instant from, Instant to) {
        return (Object[]) entityManager.createQuery(jpql)
                .setParameter("from", from).setParameter("to", to).getSingleResult();
    }

    /**
     * @param timeField {@code paidAt} (alınan) ya da {@code cancelledAt} (iptal edilen)
     * @param saleLink {@code not null}: satışla alınan; {@code null}: borç tahsilatı
     */
    private MethodAmounts byMethod(String timeField, String saleLink, Instant from, Instant to) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createQuery(PAYMENTS_BY_METHOD.formatted(timeField, saleLink))
                .setParameter("from", from).setParameter("to", to).getResultList();
        MethodAmounts amounts = MethodAmounts.NONE;
        for (Object[] row : rows) {
            amounts = amounts.with((PaymentMethod) row[0], money(row[1]));
        }
        return amounts;
    }

    /** @param timeField {@code paidAt} (ödenen) ya da {@code cancelledAt} (iptal edilen) */
    private MethodAmounts supplierPayments(String timeField, Instant from, Instant to) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createQuery(SUPPLIER_PAYMENTS_BY_METHOD.formatted(timeField))
                .setParameter("from", from).setParameter("to", to).getResultList();
        MethodAmounts amounts = MethodAmounts.NONE;
        for (Object[] row : rows) {
            amounts = amounts.with((PaymentMethod) row[0], money(row[1]));
        }
        return amounts;
    }

    private static long count(Object value) {
        return ((Number) value).longValue();
    }

    private static BigDecimal money(Object value) {
        return new BigDecimal(value.toString()).setScale(2, RoundingMode.UNNECESSARY);
    }

}
