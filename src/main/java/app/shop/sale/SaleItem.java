package app.shop.sale;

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

/**
 * Satış satırı. Bir kez yazılır, sonradan değişmez: ürünün adı, fiyatı ve KDV oranı satış
 * anındaki hâliyle saklanır; ürün kartı sonradan değişse de fiş değişmez.
 */
@Entity
@Immutable
@Table(name = "sale_item")
public class SaleItem extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sale_id", nullable = false)
    private Long saleId;

    /** Fişteki sıra, 1'den başlar. */
    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    /** Ürünün satış anındaki adı. */
    @Column(nullable = false)
    private String description;

    @Column(nullable = false)
    private int quantity;

    /** Satış anındaki KDV dahil birim fiyat. */
    @Column(name = "unit_price_gross", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPriceGross;

    @Column(name = "vat_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal vatRate;

    @Column(name = "line_total_gross", nullable = false, precision = 12, scale = 2)
    private BigDecimal lineTotalGross;

    /** Satır tutarının içindeki KDV. */
    @Column(name = "line_vat", nullable = false, precision = 12, scale = 2)
    private BigDecimal lineVat;

    /**
     * Satış anındaki birim maliyet (KDV dahil alış fiyatı); brüt kâr için. Hizmette 0; alış
     * fiyatı bilinmeyen üründe ve eski satışlarda {@code null}. Yalnızca sahibe gösterilir.
     */
    @Column(name = "unit_cost_gross", precision = 12, scale = 2)
    private BigDecimal unitCostGross;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SaleItem() {
    }

    SaleItem(Long saleId, int lineNo, Long productId, String description, int quantity, BigDecimal unitPriceGross,
            BigDecimal vatRate, BigDecimal lineTotalGross, BigDecimal lineVat, BigDecimal unitCostGross) {
        this.saleId = saleId;
        this.lineNo = lineNo;
        this.productId = productId;
        this.description = description;
        this.quantity = quantity;
        this.unitPriceGross = unitPriceGross;
        this.vatRate = vatRate;
        this.lineTotalGross = lineTotalGross;
        this.lineVat = lineVat;
        this.unitCostGross = unitCostGross;
    }

    public Long getId() {
        return id;
    }

    public Long getSaleId() {
        return saleId;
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

    public BigDecimal getUnitPriceGross() {
        return unitPriceGross;
    }

    public BigDecimal getVatRate() {
        return vatRate;
    }

    public BigDecimal getLineTotalGross() {
        return lineTotalGross;
    }

    public BigDecimal getUnitCostGross() {
        return unitCostGross;
    }

    public BigDecimal getLineVat() {
        return lineVat;
    }

}
