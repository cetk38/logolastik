package app.shop.product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import app.shop.tenancy.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;

/**
 * Stok hareketi. Stok adedi yalnızca hareket eklenerek değişir; hareket bir kez yazılır,
 * sonradan değiştirilmez ve silinmez (yanlış hareket ters bir hareketle düzeltilir).
 */
@Entity
@Immutable
@Table(name = "stock_movement")
public class StockMovement extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StockMovementType type;

    /** İşaretli: giriş artı, çıkış eksi. Sıfır olamaz. */
    @Column(nullable = false)
    private int quantity;

    /** Stok girişinde birim alış fiyatı (KDV dahil); isteğe bağlı. */
    @Column(name = "unit_cost_gross", precision = 12, scale = 2)
    private BigDecimal unitCostGross;

    private String note;

    /** Hareketi yazan kullanıcı ({@code app_user.id}). */
    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    /** Hareketi yazan formun istek kimliği; aynı form iki kez gönderilirse ikinci hareket yazılmaz. */
    @Column(name = "request_id")
    private UUID requestId;

    /** Satış ve satış iptali hareketlerinde ilgili satış; diğerlerinde {@code null}. */
    @Column(name = "sale_id")
    private Long saleId;

    /**
     * Alış faturasıyla giren stokta ve alış iptalinde ilgili alış; elle yapılan stok girişinde ve
     * diğer hareketlerde {@code null}.
     */
    @Column(name = "purchase_id")
    private Long purchaseId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected StockMovement() {
    }

    StockMovement(Long productId, StockMovementType type, int quantity, BigDecimal unitCostGross, String note,
            Long createdBy, UUID requestId, Long saleId, Long purchaseId) {
        if (quantity == 0) {
            throw new IllegalArgumentException("Hareket adedi sıfır olamaz");
        }
        this.productId = productId;
        this.type = type;
        this.quantity = quantity;
        this.unitCostGross = unitCostGross;
        this.note = note;
        this.createdBy = createdBy;
        this.requestId = requestId;
        this.saleId = saleId;
        this.purchaseId = purchaseId;
    }

    public Long getPurchaseId() {
        return purchaseId;
    }

    public Long getSaleId() {
        return saleId;
    }

    public Long getId() {
        return id;
    }

    public Long getProductId() {
        return productId;
    }

    public StockMovementType getType() {
        return type;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitCostGross() {
        return unitCostGross;
    }

    public String getNote() {
        return note;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

}
