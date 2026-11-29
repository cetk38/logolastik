package app.shop.sale;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import app.shop.common.NotFoundException;
import app.shop.customer.CustomerService;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentService;
import app.shop.product.Product;
import app.shop.product.ProductKind;
import app.shop.product.ProductService;
import app.shop.product.StockService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Satış ve satış iptali. Satış, satırları, stok hareketleri ve satış anında alınan tahsilat
 * tek işlemde yazılır; biri yazılamazsa hiçbiri yazılmaz. İptalde kayıtlar silinmez: satış
 * iptal durumuna alınır, stok ters hareketle geri eklenir, bağlı tahsilatlar iptal edilir.
 */
@Service
public class SaleService {

    /** Satış numarası sayacının adı (bkz. V6 göçü, {@code app_next_counter}). */
    private static final String SALE_NO_COUNTER = "SALE_NO";

    private final SaleRepository sales;
    private final SaleItemRepository items;
    private final CustomerService customers;
    private final ProductService products;
    private final StockService stock;
    private final PaymentService payments;
    private final EntityManager entityManager;

    SaleService(SaleRepository sales, SaleItemRepository items, CustomerService customers, ProductService products,
            StockService stock, PaymentService payments, EntityManager entityManager) {
        this.sales = sales;
        this.items = items;
        this.customers = customers;
        this.products = products;
        this.stock = stock;
        this.payments = payments;
        this.entityManager = entityManager;
    }

    /**
     * Satışı kaydeder.
     *
     * <ul>
     * <li>Stok tutulan her ürün için satış hareketi yazılır; stok yetmese de satış engellenmez.</li>
     * <li>Nakit, kart ya da havalede satış tutarı kadar tahsilat yazılır. Veresiyede yalnızca
     * şimdi alınan tutar (varsa) yazılır; veresiye satışta müşteri zorunludur.</li>
     * <li>Aynı istek kimliğiyle ikinci kez çağrılırsa yeni satış yazılmaz, ilk satış döner.</li>
     * </ul>
     *
     * @param actorId satışı kaydeden kullanıcı
     * @throws NotFoundException müşteri ya da ürünlerden biri yoksa ya da başka dükkâna aitse
     * @throws IllegalArgumentException satır yoksa, ürünlerden biri satıştan kaldırılmışsa (pasif),
     *         tutarlar geçersizse ya da veresiye kuralları sağlanmıyorsa (ekran bunları kaydetmeden
     *         önce denetler)
     */
    @Transactional
    public Created create(NewSale request, long actorId) {
        Optional<Sale> existing = request.requestId() == null ? Optional.empty()
                : sales.findByRequestId(request.requestId());
        if (existing.isPresent()) {
            return new Created(existing.get().getId(), true);
        }
        if (request.lines() == null || request.lines().isEmpty()) {
            throw new IllegalArgumentException("Satışta en az bir satır olmalı");
        }
        if (request.customerId() != null) {
            customers.get(request.customerId());
        }

        List<Product> lineProducts = new ArrayList<>();
        List<SaleCalculator.Line> calculatorLines = new ArrayList<>();
        for (NewSale.Line line : request.lines()) {
            Product product = products.get(line.productId());
            if (!product.isActive()) {
                throw new IllegalArgumentException("Pasif ürün satılamaz: " + product.getName());
            }
            lineProducts.add(product);
            // KDV oranı ürün kartından alınır; fiyat satış anında girilen fiyattır.
            calculatorLines.add(new SaleCalculator.Line(line.quantity(), line.unitPriceGross(), product.getVatRate()));
        }
        SaleCalculator.Totals totals = SaleCalculator.totals(calculatorLines);
        PaidNow paidNow = paidNow(request, totals.totalGross());

        long saleNo = nextSaleNo();
        Sale sale = sales.saveAndFlush(new Sale(saleNo, request.customerId(), request.vehicleId(),
                totals.totalGross(), totals.totalVat(), request.note(), request.requestId(), actorId));

        // Aynı ürün iki satırda olabilir; stok hareketi ürün başına bir kez yazılır. Ürünler
        // kimlik sırasıyla kilitlenir ki aynı anda gelen iki satış birbirini kilitlemesin.
        Map<Long, Integer> soldByProduct = new TreeMap<>();
        for (int i = 0; i < request.lines().size(); i++) {
            NewSale.Line line = request.lines().get(i);
            Product product = lineProducts.get(i);
            SaleCalculator.LineAmounts amounts = totals.lines().get(i);
            items.save(new SaleItem(sale.getId(), i + 1, product.getId(), product.getName(), line.quantity(),
                    line.unitPriceGross(), product.getVatRate(), amounts.totalGross(), amounts.vat(), unitCost(product)));
            if (product.tracksStock()) {
                soldByProduct.merge(product.getId(), line.quantity(), Integer::sum);
            }
        }
        soldByProduct.forEach((productId, quantity) -> stock.sell(productId, quantity, sale.getId(), actorId));

        if (paidNow.amount().signum() > 0) {
            // Para satışla aynı anda alınmış sayılır (ekstrede satışın hemen ardından gelir).
            payments.recordForSale(sale.getId(), request.customerId(), paidNow.method(), paidNow.amount(),
                    sale.getCreatedAt(), actorId);
        }
        return new Created(sale.getId(), false);
    }

    /**
     * Satışı iptal eder: stok ters hareketle geri eklenir, satışa bağlı tahsilatlar iptal
     * edilir, kimin ne zaman ve neden iptal ettiği saklanır. Hiçbir kayıt silinmez.
     *
     * @return iptal edildiyse {@code true}; satış zaten iptalse {@code false} (ikinci kez işlenmez)
     * @throws NotFoundException satış yoksa ya da başka dükkâna aitse
     */
    @Transactional
    public boolean cancel(long saleId, String reason, long actorId) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("İptalin nedeni boş olamaz");
        }
        Sale sale = get(saleId);
        // Kilit: aynı anda gelen iki iptalden ikincisi, ilki bitince satışı iptal edilmiş görür.
        entityManager.refresh(sale, LockModeType.PESSIMISTIC_WRITE);
        if (sale.isCancelled()) {
            return false;
        }
        // Müşterinin borcu değişecek: aynı anda alınan tahsilatın borç denetimiyle sıraya girer.
        if (sale.getCustomerId() != null) {
            customers.lock(sale.getCustomerId());
        }
        Instant now = Instant.now();
        sale.cancel(actorId, now, reason.strip());

        Map<Long, Integer> soldByProduct = new TreeMap<>();
        for (SaleItem item : items.findBySaleIdOrderByLineNo(saleId)) {
            soldByProduct.merge(item.getProductId(), item.getQuantity(), Integer::sum);
        }
        soldByProduct.forEach((productId, quantity) -> {
            if (products.get(productId).tracksStock()) {
                stock.restoreForCancelledSale(productId, quantity, saleId, actorId);
            }
        });
        payments.cancelForSale(saleId, actorId, now);
        return true;
    }

    /** @throws NotFoundException satış yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public Sale get(long id) {
        return sales.findById(id).orElseThrow(NotFoundException::new);
    }

    /** Satışın satırları, fişteki sırayla. */
    @Transactional(readOnly = true)
    public List<SaleItem> items(long saleId) {
        get(saleId);
        return items.findBySaleIdOrderByLineNo(saleId);
    }

    /** Verilen aralıkta ({@code from} dahil, {@code to} hariç) kaydedilen satışlar; en yenisi üstte. */
    @Transactional(readOnly = true)
    public List<Sale> createdBetween(Instant from, Instant to) {
        return sales.findCreatedBetween(from, to);
    }

    /** Aynı formdan daha önce kaydedilmiş satış; yoksa boş. */
    @Transactional(readOnly = true)
    public Optional<Long> findByRequestId(UUID requestId) {
        return requestId == null ? Optional.empty() : sales.findByRequestId(requestId).map(Sale::getId);
    }

    /** Satış anındaki birim maliyet: hizmette 0, alış fiyatı bilinmeyen üründe {@code null}. */
    private static BigDecimal unitCost(Product product) {
        return product.getKind() == ProductKind.SERVICE ? BigDecimal.ZERO.setScale(2) : product.getPurchasePriceGross();
    }

    private static PaidNow paidNow(NewSale request, BigDecimal total) {
        return switch (request.payment()) {
            case SalePayment.Paid paid -> new PaidNow(total, paid.method());
            case SalePayment.Credit credit -> {
                if (request.customerId() == null) {
                    throw new IllegalArgumentException("Veresiye satışta müşteri zorunludur");
                }
                BigDecimal amount = credit.paidNow() == null ? BigDecimal.ZERO : credit.paidNow();
                if (amount.signum() < 0 || amount.compareTo(total) > 0) {
                    throw new IllegalArgumentException("Şimdi alınan tutar 0 ile satış tutarı arasında olmalı");
                }
                if (amount.signum() > 0 && credit.method() == null) {
                    throw new IllegalArgumentException("Şimdi alınan tutarın ödeme yöntemi seçilmeli");
                }
                yield new PaidNow(amount, credit.method());
            }
        };
    }

    /** Dükkânın sıradaki satış numarası; satışla aynı işlemde alınır, sırada boşluk kalmaz. */
    private long nextSaleNo() {
        Object next = entityManager.createNativeQuery("select app_next_counter(:name)")
                .setParameter("name", SALE_NO_COUNTER)
                .getSingleResult();
        return ((Number) next).longValue();
    }

    private record PaidNow(BigDecimal amount, PaymentMethod method) {
    }

    /** @param duplicate bu istek daha önce işlenmişti; yeni satış yazılmadı */
    public record Created(long saleId, boolean duplicate) {
    }

}
