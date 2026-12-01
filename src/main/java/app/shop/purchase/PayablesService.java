package app.shop.purchase;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import app.shop.common.NotFoundException;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentStatus;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tedarikçilere borç ve vade takibi.
 *
 * <p>Borç = iptal edilmemiş alışlar − iptal edilmemiş ödemeler. Ödemeler faturalara elle
 * bağlanmaz: vadesi en eski alıştan başlayarak düşülür (aynı vadede önce fatura tarihi eski
 * olan, sonra önce kaydedilen). Böylece hangi alışın ne kadarının açık kaldığı ve vadesinin
 * geçip geçmediği kendiliğinden bulunur.
 *
 * <p>Sorgular düz SQL değil JPQL'dir: Hibernate her tabloya {@code tenant_id} koşulunu kendisi ekler.
 */
@Service
public class PayablesService {

    /** "Bu hafta ödenecekler": bugünden itibaren bu kadar gün (bugün dahil). */
    public static final int THIS_WEEK_DAYS = 7;

    private static final String PURCHASED = """
            select coalesce(sum(p.totalGross), 0) from Purchase p
            where p.supplierId = :supplierId and p.status = :completed
            """;
    private static final String PAID = """
            select coalesce(sum(sp.amount), 0) from SupplierPayment sp
            where sp.supplierId = :supplierId and sp.status = :completed
            """;
    private static final String PAID_BY_SUPPLIER = """
            select sp.supplierId, sum(sp.amount) from SupplierPayment sp
            where sp.status = :completed group by sp.supplierId
            """;

    private static final Comparator<Purchase> OLDEST_DUE_FIRST = Comparator.comparing(Purchase::getDueDate)
            .thenComparing(Purchase::getInvoiceDate)
            .thenComparing(Purchase::getId);

    private final PurchaseRepository purchases;
    private final SupplierPaymentRepository payments;
    private final SupplierService suppliers;
    private final EntityManager entityManager;

    PayablesService(PurchaseRepository purchases, SupplierPaymentRepository payments, SupplierService suppliers,
            EntityManager entityManager) {
        this.purchases = purchases;
        this.payments = payments;
        this.suppliers = suppliers;
        this.entityManager = entityManager;
    }

    /**
     * Tedarikçiye borç; eksiyse tedarikçi dükkâna borçludur (ör. ödenmiş alış iptal edildi).
     *
     * @throws NotFoundException tedarikçi yoksa ya da başka dükkâna aitse
     */
    @Transactional(readOnly = true)
    public BigDecimal balance(long supplierId) {
        suppliers.get(supplierId);
        return computeBalance(supplierId);
    }

    /**
     * Tedarikçinin açık (tamamı ödenmemiş) alışları, vadesi en eski olan üstte.
     *
     * @throws NotFoundException tedarikçi yoksa ya da başka dükkâna aitse
     */
    @Transactional(readOnly = true)
    public List<OpenItem> openItems(long supplierId, LocalDate today) {
        Supplier supplier = suppliers.get(supplierId);
        List<Purchase> completed = purchases.findBySupplierIdOrderByInvoiceDateAscIdAsc(supplierId).stream()
                .filter(purchase -> !purchase.isCancelled())
                .sorted(OLDEST_DUE_FIRST)
                .toList();
        BigDecimal paid = money(entityManager.createQuery(PAID)
                .setParameter("supplierId", supplierId).setParameter("completed", PaymentStatus.COMPLETED)
                .getSingleResult());
        return allocate(supplier.getName(), completed, paid, today);
    }

    /** Bütün tedarikçilere borç ve vadeler (ana ekran, tedarikçi listesi). */
    @Transactional(readOnly = true)
    public Overview overview(LocalDate today) {
        Map<Long, String> names = new HashMap<>();
        suppliers.all().forEach(supplier -> names.put(supplier.getId(), supplier.getName()));

        Map<Long, List<Purchase>> bySupplier = new HashMap<>();
        for (Purchase purchase : purchases.findByStatusOrderByDueDateAscInvoiceDateAscIdAsc(PurchaseStatus.COMPLETED)) {
            bySupplier.computeIfAbsent(purchase.getSupplierId(), id -> new ArrayList<>()).add(purchase);
        }
        Map<Long, BigDecimal> paidBySupplier = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createQuery(PAID_BY_SUPPLIER)
                .setParameter("completed", PaymentStatus.COMPLETED).getResultList();
        for (Object[] row : rows) {
            paidBySupplier.put(((Number) row[0]).longValue(), money(row[1]));
        }

        List<OpenItem> open = new ArrayList<>();
        Map<Long, BigDecimal> balances = new HashMap<>();
        for (Long supplierId : names.keySet()) {
            List<Purchase> list = bySupplier.getOrDefault(supplierId, List.of());
            BigDecimal paid = paidBySupplier.getOrDefault(supplierId, BigDecimal.ZERO.setScale(2));
            BigDecimal purchased = list.stream().map(Purchase::getTotalGross).reduce(BigDecimal.ZERO, BigDecimal::add);
            balances.put(supplierId, purchased.subtract(paid).setScale(2, RoundingMode.UNNECESSARY));
            open.addAll(allocate(names.get(supplierId), list.stream().sorted(OLDEST_DUE_FIRST).toList(), paid, today));
        }
        open.sort(Comparator.comparing(OpenItem::dueDate).thenComparing(OpenItem::purchaseId));

        BigDecimal total = open.stream().map(OpenItem::remaining).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<OpenItem> overdue = open.stream().filter(OpenItem::overdue).toList();
        LocalDate weekEnd = today.plusDays(THIS_WEEK_DAYS - 1);
        List<OpenItem> thisWeek = open.stream()
                .filter(item -> !item.overdue() && !item.dueDate().isAfter(weekEnd))
                .toList();
        return new Overview(scale(total), scale(sum(overdue)), overdue.size(), scale(sum(thisWeek)), thisWeek.size(),
                open, balances);
    }

    /**
     * Tedarikçiye ödeme yapar. Tutar borçtan fazla olamaz. Aynı istek kimliğiyle ikinci kez
     * çağrılırsa yeni kayıt yazılmaz, ilk ödeme döner.
     *
     * @throws NotFoundException tedarikçi yoksa ya da başka dükkâna aitse
     * @throws AmountExceedsPayableException tutar borçtan fazlaysa
     * @throws IllegalArgumentException tutar sıfır ya da eksiyse, iki ondalıktan fazlaysa ya da
     *         yöntem yoksa (ekran bunları kaydetmeden önce denetler)
     */
    @Transactional
    public Paid pay(long supplierId, PaymentMethod method, BigDecimal amount, String note, UUID requestId,
            long actorId) {
        if (method == null) {
            throw new IllegalArgumentException("Ödeme yöntemi seçilmeli");
        }
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
            throw new IllegalArgumentException("Ödeme tutarı sıfırdan büyük ve en çok iki ondalıklı olmalı");
        }
        if (requestId != null) {
            Optional<SupplierPayment> existing = payments.findByRequestId(requestId);
            if (existing.isPresent()) {
                return new Paid(existing.get().getId(), true, computeBalance(supplierId));
            }
        }
        suppliers.lock(supplierId);
        BigDecimal payable = computeBalance(supplierId);
        if (amount.compareTo(payable) > 0) {
            throw new AmountExceedsPayableException(payable.max(BigDecimal.ZERO.setScale(2)));
        }
        SupplierPayment payment = payments.save(new SupplierPayment(supplierId, null, method,
                amount.setScale(2, RoundingMode.UNNECESSARY), Instant.now(), note == null || note.isBlank() ? null
                        : note.strip(), requestId, actorId));
        return new Paid(payment.getId(), false, payable.subtract(amount));
    }

    /**
     * Ödemeyi iptal eder: kayıt silinmez, tutar tedarikçiye borca geri eklenir. Alışla birlikte
     * yapılan (peşin) ödeme buradan iptal edilmez; alış iptal edilir.
     *
     * @return iptal edildiyse {@code true}; zaten iptalse {@code false}
     * @throws NotFoundException ödeme yoksa ya da başka dükkâna aitse
     * @throws IllegalStateException ödeme alışla birlikte yapıldıysa
     */
    @Transactional
    public boolean cancelPayment(long paymentId, String reason, long actorId) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("İptalin nedeni boş olamaz");
        }
        SupplierPayment payment = getPayment(paymentId);
        if (payment.isWithPurchase()) {
            throw new IllegalStateException("Alışla birlikte yapılan ödeme alış iptal edilerek geri alınır");
        }
        entityManager.refresh(payment, LockModeType.PESSIMISTIC_WRITE);
        if (payment.isCancelled()) {
            return false;
        }
        suppliers.lock(payment.getSupplierId());
        payment.cancel(actorId, Instant.now(), reason.strip());
        return true;
    }

    /** @throws NotFoundException ödeme yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public SupplierPayment getPayment(long id) {
        return payments.findById(id).orElseThrow(NotFoundException::new);
    }

    /** Aynı formdan daha önce kaydedilmiş ödeme; yoksa boş. */
    @Transactional(readOnly = true)
    public Optional<SupplierPayment> findPaymentByRequestId(UUID requestId) {
        return requestId == null ? Optional.empty() : payments.findByRequestId(requestId);
    }

    /**
     * Tedarikçinin hesap ekstresi: alışlar ve ödemeler, en yenisi üstte; her satırda o hareketten
     * sonraki borç. İptal edilen kayıtlar "iptal" olarak kalır, borcu değiştirmez.
     *
     * @throws NotFoundException tedarikçi yoksa ya da başka dükkâna aitse
     */
    @Transactional(readOnly = true)
    public List<Entry> statement(long supplierId) {
        suppliers.get(supplierId);
        List<Entry> chronological = new ArrayList<>();
        for (Purchase purchase : purchases.findBySupplierIdOrderByInvoiceDateAscIdAsc(supplierId)) {
            chronological.add(new Entry(Kind.PURCHASE, purchase.getId(), purchase.getInvoiceDate(),
                    purchase.getCreatedAt(), purchase.getPurchaseNo(), purchase.getDocumentNo(), purchase.getDueDate(),
                    purchase.getTotalGross(), purchase.isCancelled(), null, null));
        }
        for (SupplierPayment payment : payments.findBySupplierIdOrderByPaidAtAscIdAsc(supplierId)) {
            LocalDate day = payment.getPaidAt().atZone(PurchaseService.ISTANBUL).toLocalDate();
            chronological.add(new Entry(Kind.PAYMENT, payment.getId(), day, payment.getPaidAt(), null, null, null,
                    payment.getAmount(), payment.isCancelled(), payment.getMethod(), null));
        }
        // Tarihe göre; aynı günde kaydedildiği sırayla.
        chronological.sort(Comparator.comparing(Entry::date).thenComparing(Entry::recordedAt));
        List<Entry> withBalance = new ArrayList<>();
        BigDecimal running = BigDecimal.ZERO.setScale(2);
        for (Entry entry : chronological) {
            if (!entry.cancelled()) {
                running = entry.kind() == Kind.PURCHASE ? running.add(entry.amount()) : running.subtract(entry.amount());
            }
            withBalance.add(entry.withBalance(running));
        }
        return withBalance.reversed();
    }

    private BigDecimal computeBalance(long supplierId) {
        BigDecimal purchased = money(entityManager.createQuery(PURCHASED)
                .setParameter("supplierId", supplierId).setParameter("completed", PurchaseStatus.COMPLETED)
                .getSingleResult());
        BigDecimal paid = money(entityManager.createQuery(PAID)
                .setParameter("supplierId", supplierId).setParameter("completed", PaymentStatus.COMPLETED)
                .getSingleResult());
        return purchased.subtract(paid);
    }

    /** Ödenen toplamı vadesi en eski alıştan başlayarak düşer; kalanı olan alışları döner. */
    static List<OpenItem> allocate(String supplierName, List<Purchase> oldestDueFirst, BigDecimal paid,
            LocalDate today) {
        BigDecimal left = paid;
        List<OpenItem> open = new ArrayList<>();
        for (Purchase purchase : oldestDueFirst) {
            BigDecimal covered = left.min(purchase.getTotalGross()).max(BigDecimal.ZERO);
            left = left.subtract(covered);
            BigDecimal remaining = purchase.getTotalGross().subtract(covered);
            if (remaining.signum() > 0) {
                open.add(new OpenItem(purchase.getId(), purchase.getPurchaseNo(), purchase.getSupplierId(),
                        supplierName, purchase.getDocumentNo(), purchase.getInvoiceDate(), purchase.getDueDate(),
                        purchase.getTotalGross(), scale(remaining), purchase.getDueDate().isBefore(today)));
            }
        }
        return open;
    }

    private static BigDecimal sum(List<OpenItem> items) {
        return items.stream().map(OpenItem::remaining).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    private static BigDecimal money(Object value) {
        return new BigDecimal(value.toString()).setScale(2, RoundingMode.UNNECESSARY);
    }

    /**
     * Tamamı ödenmemiş alış.
     *
     * @param remaining açık kalan tutar
     * @param overdue vade tarihi bugünden önce
     */
    public record OpenItem(long purchaseId, long purchaseNo, long supplierId, String supplierName, String documentNo,
            LocalDate invoiceDate, LocalDate dueDate, BigDecimal total, BigDecimal remaining, boolean overdue) {
    }

    /**
     * @param total bütün tedarikçilere açık borç
     * @param overdueTotal vadesi geçen tutar
     * @param thisWeekTotal bugünden itibaren 7 gün içinde vadesi gelen tutar (vadesi geçenler hariç)
     * @param open açık alışlar, vadesi en eski olan üstte
     * @param balances tedarikçi kimliğine göre borç (eksi: tedarikçi dükkâna borçlu)
     */
    public record Overview(BigDecimal total, BigDecimal overdueTotal, int overdueCount, BigDecimal thisWeekTotal,
            int thisWeekCount, List<OpenItem> open, Map<Long, BigDecimal> balances) {

        /** Tedarikçinin borcu; hiç alışı yoksa sıfır. */
        public BigDecimal balanceOf(long supplierId) {
            return balances.getOrDefault(supplierId, BigDecimal.ZERO.setScale(2));
        }

        /** Tedarikçinin en yakın açık vadesi; yoksa {@code null}. */
        public LocalDate nextDueOf(long supplierId) {
            return open.stream().filter(item -> item.supplierId() == supplierId).map(OpenItem::dueDate)
                    .findFirst().orElse(null);
        }
    }

    /** @param remainingPayable ödemeden sonra kalan borç */
    public record Paid(long paymentId, boolean duplicate, BigDecimal remainingPayable) {
    }

    public enum Kind {
        PURCHASE,
        PAYMENT
    }

    /**
     * Ekstre satırı.
     *
     * @param date alışta fatura tarihi, ödemede ödeme günü (İstanbul)
     * @param purchaseNo, documentNo, dueDate yalnızca alışta
     * @param method yalnızca ödemede
     * @param balanceAfter bu hareketten sonraki borç
     */
    public record Entry(Kind kind, long id, LocalDate date, Instant recordedAt, Long purchaseNo, String documentNo,
            LocalDate dueDate, BigDecimal amount, boolean cancelled, PaymentMethod method, BigDecimal balanceAfter) {

        Entry withBalance(BigDecimal balance) {
            return new Entry(kind, id, date, recordedAt, purchaseNo, documentNo, dueDate, amount, cancelled, method,
                    balance);
        }
    }

}
