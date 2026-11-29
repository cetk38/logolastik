package app.shop.report;

import static app.shop.report.DailyReportService.ISTANBUL;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import app.shop.payment.PaymentStatus;
import app.shop.product.ProductKind;
import app.shop.sale.SaleStatus;
import app.shop.tire.Season;
import app.shop.tirehotel.StorageStatus;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ana ekrandaki genel bakış: bu ayın satışı, tahsilatı ve brüt kârı, son 12 ay, en çok satılan
 * ürünler, raftaki emanet lastikler. Satış rakamları iptal edilmemiş satışların KDV dahil
 * toplamıdır ve şu anki durumu gösterir (gün sonunun "olay günü" kuralından farklı). Ay sınırı
 * İstanbul saatidir.
 *
 * <p>Sorgular düz SQL değil JPQL'dir: Hibernate her tabloya {@code tenant_id} koşulunu kendisi ekler.
 */
@Service
public class OverviewService {

    /** Grafikteki ay sayısı (bu ay dahil). */
    public static final int MONTHS = 12;

    /** "En çok satılanlar" listesindeki ürün sayısı. */
    public static final int TOP_PRODUCTS = 5;

    private static final String PREVIOUS_PERIOD_AND_COUNT = """
            select coalesce(sum(case when s.createdAt < :previousTo then s.totalGross end), 0),
                   coalesce(sum(case when s.createdAt >= :monthFrom then 1 else 0 end), 0)
            from Sale s
            where s.status = :completed and s.createdAt >= :previousFrom and s.createdAt < :now
            """;
    private static final String COLLECTED = """
            select coalesce(sum(p.amount), 0) from Payment p
            where p.status = :completed and p.paidAt >= :from and p.paidAt < :to
            """;
    /**
     * Brüt kâr: satır tutarı − adet × satış anındaki birim maliyet (KDV dahil). Maliyeti
     * bilinmeyen satırın kârı toplamı {@code null} olur ve toplama girmez; bu satırlar ayrıca sayılır.
     */
    private static final String GROSS_PROFIT = """
            select coalesce(sum(si.lineTotalGross - si.quantity * si.unitCostGross), 0),
                   coalesce(sum(case when si.unitCostGross is null then 1 else 0 end), 0)
            from SaleItem si
            where si.saleId in (select s.id from Sale s
                                where s.status = :completed and s.createdAt >= :from and s.createdAt < :to)
            """;
    private static final String TOP_SELLING = """
            select p.id, p.name, sum(si.quantity) from SaleItem si join Product p on p.id = si.productId
            where p.kind <> :service
              and si.saleId in (select s.id from Sale s
                                where s.status = :completed and s.createdAt >= :from and s.createdAt < :to)
            group by p.id, p.name
            order by sum(si.quantity) desc, p.name, p.id
            """;
    private static final String STORED_BY_SEASON = """
            select t.season, count(t) from TireStorage t where t.status = :stored group by t.season
            """;

    private final EntityManager entityManager;

    OverviewService(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** Bu ayın ve son 12 ayın satışı; yalnızca dükkân sahibine gösterilir. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SalesOverview sales() {
        return sales(ZonedDateTime.now(ISTANBUL));
    }

    /**
     * @param now şu an; ayın başı ve geçen ayın aynı dönemi buna göre bulunur (testler için)
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SalesOverview sales(ZonedDateTime now) {
        ZonedDateTime local = now.withZoneSameInstant(ISTANBUL);
        YearMonth thisMonth = YearMonth.from(local);
        Instant to = local.toInstant();
        Instant monthFrom = startOf(thisMonth);

        List<MonthTotal> months = monthTotals(thisMonth, to);
        BigDecimal monthTotal = months.getLast().total();

        Object[] row = (Object[]) entityManager.createQuery(PREVIOUS_PERIOD_AND_COUNT)
                .setParameter("completed", SaleStatus.COMPLETED)
                .setParameter("previousFrom", startOf(thisMonth.minusMonths(1)))
                .setParameter("previousTo", local.minusMonths(1).toInstant())
                .setParameter("monthFrom", monthFrom)
                .setParameter("now", to)
                .getSingleResult();
        BigDecimal previousPeriod = money(row[0]);
        long monthCount = ((Number) row[1]).longValue();

        BigDecimal collected = money(entityManager.createQuery(COLLECTED)
                .setParameter("completed", PaymentStatus.COMPLETED)
                .setParameter("from", monthFrom).setParameter("to", to)
                .getSingleResult());

        Object[] profit = (Object[]) entityManager.createQuery(GROSS_PROFIT)
                .setParameter("completed", SaleStatus.COMPLETED)
                .setParameter("from", monthFrom).setParameter("to", to)
                .getSingleResult();

        return new SalesOverview(thisMonth, monthTotal, monthCount, previousPeriod,
                changePercent(monthTotal, previousPeriod), collected, money(profit[0]),
                ((Number) profit[1]).longValue(), months);
    }

    /** Bu ay en çok satılan ürünler (hizmetler hariç), adede göre. */
    @Transactional(readOnly = true)
    public List<TopProduct> topProducts() {
        return topProducts(ZonedDateTime.now(ISTANBUL));
    }

    @Transactional(readOnly = true)
    public List<TopProduct> topProducts(ZonedDateTime now) {
        ZonedDateTime local = now.withZoneSameInstant(ISTANBUL);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createQuery(TOP_SELLING)
                .setParameter("service", ProductKind.SERVICE)
                .setParameter("completed", SaleStatus.COMPLETED)
                .setParameter("from", startOf(YearMonth.from(local)))
                .setParameter("to", local.toInstant())
                .setMaxResults(TOP_PRODUCTS)
                .getResultList();
        return rows.stream()
                .map(row -> new TopProduct(((Number) row[0]).longValue(), (String) row[1],
                        ((Number) row[2]).longValue()))
                .toList();
    }

    /** Raftaki (teslim edilmemiş) emanet takımları, mevsime göre. */
    @Transactional(readOnly = true)
    public StoredTires storedTires() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createQuery(STORED_BY_SEASON)
                .setParameter("stored", StorageStatus.STORED)
                .getResultList();
        Map<Season, Long> counts = new EnumMap<>(Season.class);
        for (Object[] row : rows) {
            counts.put((Season) row[0], ((Number) row[1]).longValue());
        }
        List<SeasonCount> bySeason = new ArrayList<>();
        long total = 0;
        for (Season season : Season.values()) {
            long count = counts.getOrDefault(season, 0L);
            bySeason.add(new SeasonCount(season, count));
            total += count;
        }
        return new StoredTires(total, bySeason);
    }

    /**
     * Son 12 ayın toplamları, eskiden yeniye. Tek sorguda: her ay için ayrı bir koşullu toplam.
     * Bu ayın toplamı şu ana kadardır.
     */
    private List<MonthTotal> monthTotals(YearMonth thisMonth, Instant to) {
        YearMonth first = thisMonth.minusMonths(MONTHS - 1);
        StringBuilder jpql = new StringBuilder("select ");
        for (int i = 0; i < MONTHS; i++) {
            if (i > 0) {
                jpql.append(", ");
            }
            jpql.append("coalesce(sum(case when s.createdAt >= :b").append(i)
                    .append(" and s.createdAt < :b").append(i + 1).append(" then s.totalGross end), 0)");
        }
        jpql.append(" from Sale s where s.status = :completed and s.createdAt >= :b0 and s.createdAt < :b")
                .append(MONTHS);

        var query = entityManager.createQuery(jpql.toString()).setParameter("completed", SaleStatus.COMPLETED);
        for (int i = 0; i < MONTHS; i++) {
            query.setParameter("b" + i, startOf(first.plusMonths(i)));
        }
        query.setParameter("b" + MONTHS, to);

        Object[] totals = (Object[]) query.getSingleResult();
        List<MonthTotal> months = new ArrayList<>(MONTHS);
        for (int i = 0; i < MONTHS; i++) {
            months.add(new MonthTotal(first.plusMonths(i), money(totals[i])));
        }
        return months;
    }

    /** Ayın ilk anı, İstanbul saatiyle. */
    static Instant startOf(YearMonth month) {
        return month.atDay(1).atStartOfDay(ISTANBUL).toInstant();
    }

    /** Geçen ayın aynı dönemine göre yüzde değişim; geçen ay satış yoksa {@code null}. */
    static Integer changePercent(BigDecimal current, BigDecimal previous) {
        if (previous.signum() == 0) {
            return null;
        }
        return current.subtract(previous).multiply(BigDecimal.valueOf(100))
                .divide(previous, 0, RoundingMode.HALF_UP).intValueExact();
    }

    private static BigDecimal money(Object value) {
        return new BigDecimal(value.toString()).setScale(2, RoundingMode.UNNECESSARY);
    }

    /**
     * Bu ayın satışı.
     *
     * @param monthTotal ayın başından şu ana iptal edilmemiş satışların toplamı
     * @param previousPeriod geçen ayın başından geçen ayın bugününe (aynı saate) kadarki toplam
     * @param changePercent {@code previousPeriod}'a göre yüzde değişim; geçen ay satış yoksa {@code null}
     * @param collected bu ay alınan para (satışta alınan ve borç tahsilatı; iptal edilmemiş)
     * @param grossProfit bu ayın brüt kârı (KDV dahil satış − alış); maliyeti bilinen satırlardan
     * @param linesWithoutCost bu ay alış fiyatı bilinmeyen satır sayısı (kâra katılmadı)
     * @param months son 12 ay, eskiden yeniye; sonuncusu bu ay
     */
    public record SalesOverview(YearMonth month, BigDecimal monthTotal, long monthCount, BigDecimal previousPeriod,
            Integer changePercent, BigDecimal collected, BigDecimal grossProfit, long linesWithoutCost,
            List<MonthTotal> months) {
    }

    public record MonthTotal(YearMonth month, BigDecimal total) {
    }

    public record TopProduct(long productId, String name, long quantity) {
    }

    public record StoredTires(long total, List<SeasonCount> bySeason) {
    }

    public record SeasonCount(Season season, long count) {
    }

}
