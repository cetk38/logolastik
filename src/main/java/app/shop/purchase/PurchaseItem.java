package app.shop.purchase;

import java.math.BigDecimal;
import java.time.Instant;

import app.shop.tenancy.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;

/** Alış satırı. Bir kez yazılır, sonradan değişmez: ürünün adı ve fiyatı alış anındaki hâlidir. */
@Entity
@Immutable
@Table(name = "purchase_item")
public class PurchaseItem extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "purchase_id", nullable = false)
    private Long purchaseId;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(nullable = false)
    private String description;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "unit_cost_gross", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitCostGross;

    @Column(name = "vat_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal vatRate;

    @Column(name = "line_total_gross", nullable = false, precision = 12, scale = 2)
    private BigDecimal lineTotalGross;

    @Column(name = "line_vat", nullable = false, precision = 12, scale = 2)
    private BigDecimal lineVat;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PurchaseItem() {
    }

    PurchaseItem(Long purchaseId, int lineNo, Long productId, String description, int quantity,
            BigDecimal unitCostGross, BigDecimal vatRate, BigDecimal lineTotalGross, BigDecimal lineVat) {
        this.purchaseId = purchaseId;
        this.lineNo = lineNo;
        this.productId = productId;
        this.description = description;
        this.quantity = quantity;
        this.unitCostGross = unitCostGross;
        this.vatRate = vatRate;
        this.lineTotalGross = lineTotalGross;
        this.lineVat = lineVat;
    }

    public Long getId() {
        return id;
    }

    public Long getPurchaseId() {
        return purchaseId;
    }

    public int getLineNo() {
        return lineNo;
    }

    public Long getProductId() {
        return productId;
    }

    public String getDescription() {
        return description;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitCostGross() {
        return unitCostGross;
    }

    public BigDecimal getVatRate() {
        return vatRate;
    }

    public BigDecimal getLineTotalGross() {
        return lineTotalGross;
    }

    public BigDecimal getLineVat() {
        return lineVat;
    }

}
