package app.shop.purchase;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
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
 * Alış faturası. Bir kez yazılır; sonradan yalnızca iptal edilebilir (veritabanı da zorlar,
 * V14). İptal edilen alış numarasını ve tutarlarını korur.
 */
@Entity
@Table(name = "purchase")
public class Purchase extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "purchase_no", nullable = false, updatable = false)
    private long purchaseNo;

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private Long supplierId;

    @Column(name = "document_no", updatable = false, length = 30)
    private String documentNo;

    @Column(name = "invoice_date", nullable = false, updatable = false)
    private LocalDate invoiceDate;

    @Column(name = "due_date", nullable = false, updatable = false)
    private LocalDate dueDate;

    @Column(name = "total_gross", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal totalGross;

    @Column(name = "total_vat", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal totalVat;

    @Column(updatable = false)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PurchaseStatus status = PurchaseStatus.COMPLETED;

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

    protected Purchase() {
    }

    Purchase(long purchaseNo, Long supplierId, String documentNo, LocalDate invoiceDate, LocalDate dueDate,
            BigDecimal totalGross, BigDecimal totalVat, String note, UUID requestId, Long createdBy) {
        this.purchaseNo = purchaseNo;
        this.supplierId = supplierId;
        this.documentNo = documentNo;
        this.invoiceDate = invoiceDate;
        this.dueDate = dueDate;
        this.totalGross = totalGross;
        this.totalVat = totalVat;
        this.note = note;
        this.requestId = requestId;
        this.createdBy = createdBy;
    }

    void cancel(long userId, Instant when, String reason) {
        this.status = PurchaseStatus.CANCELLED;
        this.cancelledBy = userId;
        this.cancelledAt = when;
        this.cancelReason = reason;
    }

    public boolean isCancelled() {
        return status == PurchaseStatus.CANCELLED;
    }

    public Long getId() {
        return id;
    }

    public long getPurchaseNo() {
        return purchaseNo;
    }

    public Long getSupplierId() {
        return supplierId;
    }

    public String getDocumentNo() {
        return documentNo;
    }

    public LocalDate getInvoiceDate() {
        return invoiceDate;
    }

    public LocalDate getDueDate() {
        return dueDate;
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

    public PurchaseStatus getStatus() {
        return status;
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
