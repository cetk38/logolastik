package app.shop.product;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import app.shop.common.NotFoundException;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stok adedini değiştirmenin tek yolu. Her değişiklik bir {@link StockMovement} satırı
 * olarak yazılır; ürünün adedini aynı işlem içinde veritabanı günceller (bkz. V4 göçü).
 * Uygulama {@code product.quantity} sütununa doğrudan yazamaz.
 */
@Service
public class StockService {

    /** Yeni ürün adetle açıldığında yazılan hareketin notu. */
    public static final String OPENING_NOTE = "Açılış stoğu";

    private final ProductService products;
    private final StockMovementRepository movements;
    private final EntityManager entityManager;

    StockService(ProductService products, StockMovementRepository movements, EntityManager entityManager) {
        this.products = products;
        this.movements = movements;
        this.entityManager = entityManager;
    }

    /**
     * Stok girişi: gelen malı stoğa ekler. Birim alış fiyatı verilirse ürünün son alış
     * fiyatı da güncellenir.
     *
     * @param quantity eklenen adet; sıfırdan büyük olmalı
     * @param unitCostGross birim alış fiyatı (KDV dahil) ya da {@code null}
     * @throws NotFoundException ürün yoksa ya da başka dükkâna aitse
     * @throws StockNotTrackedException ürün hizmetse
     */
    @Transactional
    public void receive(long productId, int quantity, BigDecimal unitCostGross, String note, long actorId) {
        receive(productId, quantity, unitCostGross, note, actorId, null);
    }

    /**
     * Stok girişi, tekrar korumasıyla. Ekrandan gelen girişler bunu kullanır: aynı form iki
     * kez gönderilirse (çift dokunuş, yanıtı kaybolan isteğin yenilenmesi) stok bir kez artar.
     *
     * @param requestId formun istek kimliği; {@code null} ise tekrar koruması yapılmaz
     * @return giriş yazıldıysa {@code true}; bu kimlikle daha önce yazılmışsa {@code false}
     */
    @Transactional
    public boolean receive(long productId, int quantity, BigDecimal unitCostGross, String note, long actorId,
            UUID requestId) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Stok girişinde adet sıfırdan büyük olmalı");
        }
        // Önce kilit: aynı anda gelen iki eş istekten ikincisi, ilki bitince burada onu görür.
        Product product = lock(productId);
        if (requestId != null && movements.existsByRequestId(requestId)) {
            return false;
        }
        record(product, StockMovementType.PURCHASE, quantity, unitCostGross, note, actorId, requestId, null, null);
        if (unitCostGross != null) {
            product.setPurchasePriceGross(unitCostGross);
        }
        return true;
    }

    /**
     * Düzeltme: stoğu rafta sayılan adede getirir. Aradaki fark bir hareket olarak yazılır.
     *
     * @param countedQuantity rafta sayılan adet
     * @param reason düzeltmenin nedeni; zorunlu
     * @return yazılan fark (artı ya da eksi); stok zaten o adetteyse 0 ve hareket yazılmaz
     * @throws NotFoundException ürün yoksa ya da başka dükkâna aitse
     * @throws StockNotTrackedException ürün hizmetse
     */
    @Transactional
    public int adjustTo(long productId, int countedQuantity, String reason, long actorId) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Düzeltmenin nedeni boş olamaz");
        }
        Product product = lock(productId);
        int difference = countedQuantity - product.getQuantity();
        if (difference != 0) {
            record(product, StockMovementType.ADJUSTMENT, difference, null, reason, actorId, null, null, null);
        }
        return difference;
    }

    /**
     * Yeni ürünün açılış stoğunu yazar. Adet sıfırsa hareket yazılmaz.
     *
     * @throws NotFoundException ürün yoksa ya da başka dükkâna aitse
     * @throws StockNotTrackedException ürün hizmetse
     */
    @Transactional
    public void open(long productId, int quantity, long actorId) {
        if (quantity == 0) {
            return;
        }
        record(lock(productId), StockMovementType.ADJUSTMENT, quantity, null, OPENING_NOTE, actorId, null, null, null);
    }

    /**
     * Satış: satılan adedi stoktan düşer. Stok yetmese de düşer; adet eksiye inebilir
     * (dükkânda mal vardır ama sisteme girilmemiştir).
     *
     * @param quantity satılan adet; sıfırdan büyük olmalı
     * @throws NotFoundException ürün yoksa ya da başka dükkâna aitse
     * @throws StockNotTrackedException ürün hizmetse (hizmet satışında bu yöntem çağrılmaz)
     */
    @Transactional
    public void sell(long productId, int quantity, long saleId, long actorId) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Satılan adet sıfırdan büyük olmalı");
        }
        record(lock(productId), StockMovementType.SALE, -quantity, null, null, actorId, null, saleId, null);
    }

    /**
     * Satış iptali: satışta düşülen adedi ters hareketle stoğa geri ekler.
     *
     * @throws NotFoundException ürün yoksa ya da başka dükkâna aitse
     */
    @Transactional
    public void restoreForCancelledSale(long productId, int quantity, long saleId, long actorId) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Geri eklenen adet sıfırdan büyük olmalı");
        }
        record(lock(productId), StockMovementType.SALE_CANCEL, quantity, null, null, actorId, null, saleId, null);
    }

    /**
     * Alış faturasıyla stok girişi: adet artar, ürünün alış fiyatı bu satırın fiyatı olur.
     * Yalnızca {@code PurchaseService} çağırır (alışla aynı işlemde).
     *
     * @throws NotFoundException ürün yoksa ya da başka dükkâna aitse
     * @throws StockNotTrackedException ürün hizmetse
     */
    @Transactional
    public void receiveForPurchase(long productId, int quantity, BigDecimal unitCostGross, long purchaseId,
            long actorId) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Alınan adet sıfırdan büyük olmalı");
        }
        Product product = lock(productId);
        record(product, StockMovementType.PURCHASE, quantity, unitCostGross, null, actorId, null, null, purchaseId);
        product.setPurchasePriceGross(unitCostGross);
    }

    /**
     * Alış iptali: alışla giren adedi ters hareketle düşer (stok eksiye inebilir; mal satılmış
     * olabilir). Ürünün alış fiyatı değişmez.
     *
     * @throws NotFoundException ürün yoksa ya da başka dükkâna aitse
     */
    @Transactional
    public void reverseCancelledPurchase(long productId, int quantity, long purchaseId, long actorId) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Düşülen adet sıfırdan büyük olmalı");
        }
        record(lock(productId), StockMovementType.PURCHASE_CANCEL, -quantity, null, null, actorId, null, null,
                purchaseId);
    }

    /** Ürünün son hareketleri; en yenisi en üstte. */
    @Transactional(readOnly = true)
    public List<StockMovement> history(long productId, int limit) {
        products.get(productId);
        return movements.findByProductIdOrderByIdDesc(productId, Limit.of(limit));
    }

    /**
     * Ürün satırını kilitler ve güncel adedi okur; aynı ürüne aynı anda gelen iki işlem
     * birbirini bekler.
     */
    private Product lock(long productId) {
        Product product = products.get(productId);
        if (!product.tracksStock()) {
            throw new StockNotTrackedException(product);
        }
        entityManager.refresh(product, LockModeType.PESSIMISTIC_WRITE);
        return product;
    }

    private void record(Product product, StockMovementType type, int quantity, BigDecimal unitCostGross,
            String note, long actorId, UUID requestId, Long saleId, Long purchaseId) {
        movements.saveAndFlush(new StockMovement(product.getId(), type, quantity, unitCostGross, note, actorId,
                requestId, saleId, purchaseId));
        // Adedi veritabanı güncelledi; bellekteki ürünü tazele.
        entityManager.refresh(product);
    }

}
