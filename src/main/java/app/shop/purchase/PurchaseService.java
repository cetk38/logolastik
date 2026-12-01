package app.shop.purchase;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import app.shop.common.NotFoundException;
import app.shop.payment.PaymentStatus;
import app.shop.product.Product;
import app.shop.product.ProductService;
import app.shop.product.StockService;
import app.shop.sale.SaleCalculator;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alış faturası ve iptali. Alış, satırları, stok girişleri ve (peşin alışta) ödeme tek işlemde
 * yazılır; biri yazılamazsa hiçbiri yazılmaz. İptalde kayıtlar silinmez: alış iptal durumuna
 * alınır, stok ters hareketle düşer, alışla birlikte yapılan ödeme iptal edilir.
 */
@Service
public class PurchaseService {

    /** Tarihler İstanbul saatiyle. */
    static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    /** Alış numarası sayacının adı (bkz. {@code app_next_counter}). */
    private static final String PURCHASE_NO_COUNTER = "PURCHASE_NO";

    /** Alışla birlikte yapılan ödeme alış iptal edilince bu nedenle iptal edilir. */
    static final String CANCELLED_WITH_PURCHASE = "Alış iptal edildi";

    private final PurchaseRepository purchases;
    private final PurchaseItemRepository items;
    private final SupplierPaymentRepository payments;
    private final SupplierService suppliers;
    private final ProductService products;
    private final StockService stock;
    private final EntityManager entityManager;

    PurchaseService(PurchaseRepository purchases, PurchaseItemRepository items, SupplierPaymentRepository payments,
            SupplierService suppliers, ProductService products, StockService stock, EntityManager entityManager) {
        this.purchases = purchases;
        this.items = items;
        this.payments = payments;
        this.suppliers = suppliers;
        this.products = products;
        this.stock = stock;
        this.entityManager = entityManager;
    }

    /**
     * Alışı kaydeder.
     *
     * <ul>
     * <li>Her satır için stok girişi yazılır; ürünün alış fiyatı satırın fiyatı olur.</li>
     * <li>Vadeli alışta tedarikçiye borç yazılır; vade verilmezse fatura tarihi + tedarikçinin
     * varsayılan vadesidir. Peşin alışta tutarın tamamı alışla birlikte ödenir.</li>
     * <li>Aynı istek kimliğiyle ikinci kez çağrılırsa yeni alış yazılmaz, ilk alış döner.</li>
     * </ul>
     *
     * @param actorId alışı kaydeden kullanıcı
     * @throws NotFoundException tedarikçi ya da ürünlerden biri yoksa ya da başka dükkâna aitse
     * @throws IllegalArgumentException satır yoksa, ürünlerden biri hizmet ya da pasifse, tarihler
     *         ya da tutarlar geçersizse (ekran bunları kaydetmeden önce denetler)
     */
    @Transactional
    public Created create(NewPurchase request, long actorId) {
        Optional<Purchase> existing = request.requestId() == null ? Optional.empty()
                : purchases.findByRequestId(request.requestId());
        if (existing.isPresent()) {
            return new Created(existing.get().getId(), true);
        }
        if (request.lines() == null || request.lines().isEmpty()) {
            throw new IllegalArgumentException("Alışta en az bir satır olmalı");
        }
        LocalDate invoiceDate = request.invoiceDate();
        if (invoiceDate == null || invoiceDate.isAfter(LocalDate.now(ISTANBUL))) {
            throw new IllegalArgumentException("Fatura tarihi boş ya da ileri bir tarih olamaz");
        }
        // Borç değişecek: aynı tedarikçiye aynı anda yapılan ödemenin borç denetimiyle sıraya girer.
        Supplier supplier = suppliers.lock(request.supplierId());
        LocalDate dueDate = dueDate(request, supplier, invoiceDate);

        List<Product> lineProducts = new ArrayList<>();
        List<SaleCalculator.Line> calculatorLines = new ArrayList<>();
        for (NewPurchase.Line line : request.lines()) {
            Product product = products.get(line.productId());
            if (!product.tracksStock()) {
                throw new IllegalArgumentException("Hizmet alışa girilemez: " + product.getName());
            }
            if (!product.isActive()) {
                throw new IllegalArgumentException("Pasif ürün alışa girilemez: " + product.getName());
            }
            if (line.unitCostGross() == null || line.unitCostGross().signum() < 0) {
                throw new IllegalArgumentException("Alış fiyatı sıfır ya da daha büyük olmalı");
            }
            lineProducts.add(product);
            // KDV oranı ürün kartından alınır; tutar ve KDV satıştaki kuralla hesaplanır.
            calculatorLines.add(new SaleCalculator.Line(line.quantity(), line.unitCostGross(), product.getVatRate()));
        }
        SaleCalculator.Totals totals = SaleCalculator.totals(calculatorLines);

        Purchase purchase = purchases.saveAndFlush(new Purchase(nextPurchaseNo(), supplier.getId(),
                blankToNull(request.documentNo()), invoiceDate, dueDate, totals.totalGross(), totals.totalVat(),
                blankToNull(request.note()), request.requestId(), actorId));

        // Aynı ürün iki satırda olabilir; stok ürün başına bir kez girilir (son satırın fiyatıyla).
        // Ürünler kimlik sırasıyla kilitlenir ki aynı anda gelen iki işlem birbirini kilitlemesin.
        Map<Long, Integer> quantities = new TreeMap<>();
        Map<Long, BigDecimal> costs = new TreeMap<>();
        for (int i = 0; i < request.lines().size(); i++) {
            NewPurchase.Line line = request.lines().get(i);
            Product product = lineProducts.get(i);
            SaleCalculator.LineAmounts amounts = totals.lines().get(i);
            items.save(new PurchaseItem(purchase.getId(), i + 1, product.getId(), product.getName(), line.quantity(),
                    line.unitCostGross(), product.getVatRate(), amounts.totalGross(), amounts.vat()));
            quantities.merge(product.getId(), line.quantity(), Integer::sum);
            costs.put(product.getId(), line.unitCostGross());
        }
        quantities.forEach((productId, quantity) ->
                stock.receiveForPurchase(productId, quantity, costs.get(productId), purchase.getId(), actorId));

        if (request.paidNow() != null && totals.totalGross().signum() > 0) {
            payments.save(new SupplierPayment(supplier.getId(), purchase.getId(), request.paidNow(),
                    totals.totalGross(), Instant.now(), null, null, actorId));
        }
        return new Created(purchase.getId(), false);
    }

    /**
     * Alışı iptal eder: stok ters hareketle düşer, alışla birlikte yapılan ödeme iptal edilir,
     * kimin ne zaman ve neden iptal ettiği saklanır. Hiçbir kayıt silinmez.
     *
     * @return iptal edildiyse {@code true}; alış zaten iptalse {@code false} (ikinci kez işlenmez)
     * @throws NotFoundException alış yoksa ya da başka dükkâna aitse
     */
    @Transactional
    public boolean cancel(long purchaseId, String reason, long actorId) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("İptalin nedeni boş olamaz");
        }
        Purchase purchase = get(purchaseId);
        // Kilit: aynı anda gelen iki iptalden ikincisi, ilki bitince alışı iptal edilmiş görür.
        entityManager.refresh(purchase, LockModeType.PESSIMISTIC_WRITE);
        if (purchase.isCancelled()) {
            return false;
        }
        suppliers.lock(purchase.getSupplierId());
        Instant now = Instant.now();
        purchase.cancel(actorId, now, reason.strip());

        Map<Long, Integer> quantities = new TreeMap<>();
        for (PurchaseItem item : items.findByPurchaseIdOrderByLineNo(purchaseId)) {
            quantities.merge(item.getProductId(), item.getQuantity(), Integer::sum);
        }
        quantities.forEach((productId, quantity) ->
                stock.reverseCancelledPurchase(productId, quantity, purchaseId, actorId));
        for (SupplierPayment payment : payments.findByPurchaseIdAndStatus(purchaseId, PaymentStatus.COMPLETED)) {
            payment.cancel(actorId, now, CANCELLED_WITH_PURCHASE);
        }
        return true;
    }

    /** @throws NotFoundException alış yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public Purchase get(long id) {
        return purchases.findById(id).orElseThrow(NotFoundException::new);
    }

    /** Alışın satırları, faturadaki sırayla. */
    @Transactional(readOnly = true)
    public List<PurchaseItem> items(long purchaseId) {
        get(purchaseId);
        return items.findByPurchaseIdOrderByLineNo(purchaseId);
    }

    /** Son alışlar; fatura tarihi en yeni olan üstte. */
    @Transactional(readOnly = true)
    public List<Purchase> recent(int limit) {
        return purchases.findAllByOrderByInvoiceDateDescIdDesc(Limit.of(limit));
    }

    /** Aynı formdan daha önce kaydedilmiş alış; yoksa boş. */
    @Transactional(readOnly = true)
    public Optional<Long> findByRequestId(UUID requestId) {
        return requestId == null ? Optional.empty() : purchases.findByRequestId(requestId).map(Purchase::getId);
    }

    /** Alışla birlikte (peşin) yapılan ödeme; yoksa boş. */
    @Transactional(readOnly = true)
    public Optional<SupplierPayment> paymentWith(long purchaseId) {
        get(purchaseId);
        return payments.findByPurchaseIdAndStatus(purchaseId, PaymentStatus.COMPLETED).stream().findFirst()
                .or(() -> payments.findByPurchaseIdAndStatus(purchaseId, PaymentStatus.CANCELLED).stream().findFirst());
    }

    /** Fatura tarihi + tedarikçinin vadesi, ya da formda verilen vade; peşinde fatura tarihi. */
    private static LocalDate dueDate(NewPurchase request, Supplier supplier, LocalDate invoiceDate) {
        if (request.paidNow() != null) {
            return invoiceDate;
        }
        LocalDate due = request.dueDate() != null ? request.dueDate()
                : invoiceDate.plusDays(supplier.getPaymentTermDays());
        if (due.isBefore(invoiceDate)) {
            throw new IllegalArgumentException("Vade tarihi fatura tarihinden önce olamaz");
        }
        return due;
    }

    /** Dükkânın sıradaki alış numarası; alışla aynı işlemde alınır, sırada boşluk kalmaz. */
    private long nextPurchaseNo() {
        Object next = entityManager.createNativeQuery("select app_next_counter(:name)")
                .setParameter("name", PURCHASE_NO_COUNTER)
                .getSingleResult();
        return ((Number) next).longValue();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    /** @param duplicate bu istek daha önce işlenmişti; yeni alış yazılmadı */
    public record Created(long purchaseId, boolean duplicate) {
    }

}
