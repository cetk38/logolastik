package app.shop.sale;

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
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Satış. Mali kayıttır: silinmez, tutarları ve satırları sonradan değişmez; yalnızca iptal
 * edilebilir ve kimin, ne zaman, neden iptal ettiği saklanır. Veritabanı kullanıcısının bu
 * tabloda yalnızca iptal alanlarını güncelleme yetkisi vardır; bu yüzden diğer sütunlar
 * {@code updatable = false} eşlenir.
 */
@Entity
@Table(name = "sale")
public class Sale extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Dükkân içinde 1'den başlayan sıralı numara. */
    @Column(name = "sale_no", nullable = false, updatable = false)
    private long saleNo;

    /** Müşteri; perakende satışta {@code null}. */
    @Column(name = "customer_id", updatable = false)
    private Long customerId;

    @Column(name = "vehicle_id", updatable = false)
    private Long vehicleId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SaleStatus status = SaleStatus.COMPLETED;

    /** KDV dahil toplam. */
    @Column(name = "total_gross", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal totalGross;

    /** Toplamın içindeki KDV: satırların KDV toplamı. */
    @Column(name = "total_vat", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal totalVat;

    @Column(updatable = false)
    private String note;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason")
    private String cancelReason;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Sale() {
    }

    Sale(long saleNo, Long customerId, Long vehicleId, BigDecimal totalGross, BigDecimal totalVat, String note,
            UUID requestId, Long createdBy) {
        this.saleNo = saleNo;
        this.customerId = customerId;
        this.vehicleId = vehicleId;
        this.totalGross = totalGross;
        this.totalVat = totalVat;
        this.note = note;
        this.requestId = requestId;
        this.createdBy = createdBy;
    }

    void cancel(long userId, Instant when, String reason) {
        this.status = SaleStatus.CANCELLED;
        this.cancelledBy = userId;
        this.cancelledAt = when;
        this.cancelReason = reason;
    }

    public boolean isCancelled() {
        return status == SaleStatus.CANCELLED;
    }

    public Long getId() {
        return id;
    }

    public long getSaleNo() {
        return saleNo;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public Long getVehicleId() {
        return vehicleId;
    }

    public SaleStatus getStatus() {
        return status;
    }

    public BigDecimal getTotalGross() {
        return totalGross;
    }

    public BigDecimal getTotalVat() {
        return totalVat;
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

    public Long getCancelledBy() {
        return cancelledBy;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

}
