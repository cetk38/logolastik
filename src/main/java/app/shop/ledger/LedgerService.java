package app.shop.ledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Collator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import app.shop.common.NotFoundException;
import app.shop.customer.CustomerService;
import app.shop.payment.Payment;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentRepository;
import app.shop.payment.PaymentService;
import app.shop.sale.Sale;
import app.shop.sale.SaleRepository;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Müşteri cari hesabı: bakiye, veresiye (borçlu müşteriler), hesap ekstresi ve tahsilat.
 *
 * <p>Bakiye = iptal edilmemiş satışların toplamı − iptal edilmemiş tahsilatların toplamı.
 * Artı bakiye müşterinin borcudur; eksi bakiye dükkânın müşteriye borcudur (ör. ödenmiş bir
 * satış sonradan iptal edildiyse). Satış anında alınan para da tahsilattır.
 */
@Service
public class LedgerService {

    /** Ekstrede gösterilen en çok hareket; daha eskileri "devreden bakiye" olarak toplanır. */
    public static final int STATEMENT_LIMIT = 100;

    private static final Collator TURKISH = Collator.getInstance(Locale.forLanguageTag("tr"));

    private final LedgerRepository balances;
    private final SaleRepository sales;
    private final PaymentRepository paymentRepository;
    private final PaymentService payments;
    private final CustomerService customers;

    LedgerService(LedgerRepository balances, SaleRepository sales, PaymentRepository paymentRepository,
            PaymentService payments, CustomerService customers) {
        this.balances = balances;
        this.sales = sales;
        this.paymentRepository = paymentRepository;
        this.payments = payments;
        this.customers = customers;
    }

    /**
     * Müşterinin bakiyesi; artıysa borcudur.
     *
     * @throws app.shop.common.NotFoundException müşteri yoksa ya da başka dükkâna aitse
     */
    @Transactional(readOnly = true)
    public BigDecimal balance(long customerId) {
        customers.get(customerId);
        return computeBalance(customerId);
    }

    /** Borcu olan müşteriler: borcu büyükten küçüğe, eşit borçta ada göre. */
    @Transactional(readOnly = true)
    public List<Debtor> debtors() {
        return balances.debtorRows().stream()
                .map(row -> new Debtor(((Number) row[0]).longValue(), (String) row[1], (String) row[2],
                        money(new BigDecimal(row[3].toString()))))
                .sorted(Comparator.comparing(Debtor::debt).reversed()
                        .thenComparing(Debtor::fullName, TURKISH)
                        .thenComparing(Debtor::customerId))
                .toList();
    }

    /**
     * Müşterinin borcuna karşı tahsilat alır. Tutar borçtan fazla olamaz; borcu olmayan
     * müşteriden tahsilat alınmaz. Aynı istek kimliğiyle ikinci kez çağrılırsa yeni kayıt
     * yazılmaz, ilk tahsilat döner.
     *
     * @throws app.shop.common.NotFoundException müşteri yoksa ya da başka dükkâna aitse
     * @throws AmountExceedsDebtException tutar müşterinin borcundan fazlaysa
     * @throws IllegalArgumentException tutar sıfır ya da eksiyse, iki ondalıktan fazlaysa ya da
     *         yöntem yoksa (ekran bunları kaydetmeden önce denetler)
     */
    @Transactional
    public Collected collect(long customerId, PaymentMethod method, BigDecimal amount, String note, UUID requestId,
            long actorId) {
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Tahsilat tutarı sıfırdan büyük ve en çok iki ondalıklı olmalı");
        }
        Objects.requireNonNull(method, "method");
        // Kilit: aynı müşteriye aynı anda alınan iki tahsilat borcu birlikte aşamasın.
        customers.lock(customerId);

        Optional<Payment> existing = payments.findByRequestId(requestId);
        if (existing.isPresent()) {
            Payment payment = existing.get();
            long owner = payment.getCustomerId() == null ? customerId : payment.getCustomerId();
            return new Collected(payment.getId(), owner, true, computeBalance(owner));
        }

        BigDecimal debt = computeBalance(customerId);
        if (amount.compareTo(debt) > 0) {
            throw new AmountExceedsDebtException(debt.max(BigDecimal.ZERO.setScale(2)));
        }
        long paymentId = payments.recordCollection(customerId, method, money(amount), note, requestId, actorId);
        return new Collected(paymentId, customerId, false, money(debt.subtract(amount)));
    }

    /**
     * Satıştan bağımsız tahsilatı iptal eder; tutar müşterinin borcuna geri eklenir.
     *
     * @return iptal edildiyse {@code true}; zaten iptalse {@code false}
     * @see PaymentService#cancelCollection
     */
    @Transactional
    public boolean cancelCollection(long paymentId, String reason, long actorId) {
        return payments.cancelCollection(paymentId, reason, actorId);
    }

    /**
     * Müşterinin hesap ekstresi: satışlar ve tahsilatlar, en yenisi önce, her hareketten sonraki
     * bakiyeyle. İptal edilen kayıtlar gösterilir ama bakiyeyi değiştirmez. En çok
     * {@code limit} hareket gösterilir; daha eskileri devreden bakiyede toplanır.
     *
     * <p>Ekstre birkaç sorguyla okunur; hepsi aynı anlık görüntüyü görsün diye işlem
     * {@code REPEATABLE READ} yalıtımıyla açılır. Yoksa araya giren bir satış listede
     * görünmeyip bakiyeye girer ve bütün yürüyen bakiyeler kayar.
     *
     * @throws app.shop.common.NotFoundException müşteri yoksa ya da başka dükkâna aitse
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Statement statement(long customerId, int limit) {
        customers.get(customerId);
        // Her türden limit+1 kayıt: birleşince limit'ten fazlası varsa daha eski hareket vardır.
        List<Sale> recentSales = sales.findByCustomerIdOrderByCreatedAtDescIdDesc(customerId, Limit.of(limit + 1));
        List<Payment> recentPayments = paymentRepository.findByCustomerIdOrderByPaidAtDescIdDesc(customerId,
                Limit.of(limit + 1));

        Map<Long, Long> saleNumbers = saleNumbers(recentSales, recentPayments);
        List<Entry> merged = new ArrayList<>();
        for (Sale sale : recentSales) {
            merged.add(new Entry(Kind.SALE, sale.getId(), sale.getCreatedAt(), money(sale.getTotalGross()),
                    sale.isCancelled(), null, sale.getId(), sale.getSaleNo(), null, sale.getNote(),
                    sale.getCancelReason()));
        }
        for (Payment payment : recentPayments) {
            merged.add(new Entry(Kind.PAYMENT, payment.getId(), payment.getPaidAt(), money(payment.getAmount()),
                    payment.isCancelled(), null, payment.getSaleId(),
                    payment.getSaleId() == null ? null : saleNumbers.get(payment.getSaleId()), payment.getMethod(),
                    payment.getNote(), payment.getCancelReason()));
        }
        // En yenisi önce. Aynı anda yazılan satış ve tahsilatta tahsilat sonra yazılmıştır.
        merged.sort(Comparator.comparing(Entry::at).reversed()
                .thenComparing(entry -> entry.kind() == Kind.PAYMENT ? 0 : 1)
                .thenComparing(Comparator.comparing(Entry::id).reversed()));
        boolean hasOlder = merged.size() > limit;
        List<Entry> shown = hasOlder ? merged.subList(0, limit) : merged;

        BigDecimal balance = computeBalance(customerId);
        BigDecimal running = balance;
        List<Entry> withBalances = new ArrayList<>(shown.size());
        for (Entry entry : shown) {
            withBalances.add(entry.withBalanceAfter(running));
            running = running.subtract(entry.effect());
        }
        return new Statement(balance, List.copyOf(withBalances), money(running), hasOlder);
    }

    /** @throws app.shop.common.NotFoundException müşteri yoksa ya da başka dükkâna aitse */
    private BigDecimal computeBalance(long customerId) {
        return money(balances.balanceOf(customerId).orElseThrow(NotFoundException::new));
    }

    /** Tahsilatların bağlı olduğu satışların numaraları (pencerede olmayanlar ayrıca okunur). */
    private Map<Long, Long> saleNumbers(List<Sale> recentSales, List<Payment> recentPayments) {
        Map<Long, Long> numbers = new HashMap<>();
        recentSales.forEach(sale -> numbers.put(sale.getId(), sale.getSaleNo()));
        List<Long> missing = recentPayments.stream()
                .map(Payment::getSaleId)
                .filter(Objects::nonNull)
                .filter(saleId -> !numbers.containsKey(saleId))
                .distinct()
                .toList();
        if (!missing.isEmpty()) {
            sales.findAllById(missing).forEach(sale -> numbers.put(sale.getId(), sale.getSaleNo()));
        }
        return numbers;
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }

    /**
     * Tahsilatın sonucu.
     *
     * @param customerId tahsilatın müşterisi
     * @param duplicate bu istek daha önce işlenmişti; yeni kayıt yazılmadı
     * @param remainingDebt tahsilattan sonra müşterinin bakiyesi
     */
    public record Collected(long paymentId, long customerId, boolean duplicate, BigDecimal remainingDebt) {
    }

    /** Ekstredeki hareketin türü. */
    public enum Kind {
        SALE, PAYMENT
    }

    /**
     * Ekstredeki bir hareket.
     *
     * @param id satışın ya da tahsilatın kimliği
     * @param amount tutar (her zaman artı); satış borcu artırır, tahsilat azaltır
     * @param cancelled iptal edildi; bakiyeyi değiştirmez
     * @param balanceAfter bu hareketten sonraki bakiye
     * @param saleId satış ya da tahsilatın bağlı olduğu satış; satıştan bağımsız tahsilatta {@code null}
     * @param saleNo {@code saleId} satışının numarası
     * @param method tahsilatın yöntemi; satışta {@code null}
     * @param cancelReason iptal nedeni; satışla alınan paranın nedeni satıştadır
     */
    public record Entry(Kind kind, long id, Instant at, BigDecimal amount, boolean cancelled, BigDecimal balanceAfter,
            Long saleId, Long saleNo, PaymentMethod method, String note, String cancelReason) {

        /** Hareketin bakiyeye etkisi: satış artı, tahsilat eksi, iptal edilen sıfır. */
        public BigDecimal effect() {
            if (cancelled) {
                return BigDecimal.ZERO.setScale(2);
            }
            return kind == Kind.SALE ? amount : amount.negate();
        }

        /** Satıştan bağımsız (veresiye borcuna karşı alınan) tahsilat mı? */
        public boolean collection() {
            return kind == Kind.PAYMENT && saleId == null;
        }

        Entry withBalanceAfter(BigDecimal balance) {
            return new Entry(kind, id, at, amount, cancelled, balance, saleId, saleNo, method, note, cancelReason);
        }

    }

    /**
     * Hesap ekstresi.
     *
     * @param balance müşterinin şu anki bakiyesi
     * @param entries en yenisi önce
     * @param carriedBalance gösterilen en eski hareketten önceki bakiye (devreden)
     * @param hasOlder gösterilenden eski hareket var
     */
    public record Statement(BigDecimal balance, List<Entry> entries, BigDecimal carriedBalance, boolean hasOlder) {
    }

}
