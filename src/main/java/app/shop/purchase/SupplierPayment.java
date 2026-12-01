package app.shop.purchase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentStatus;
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
 * Tedarikçiye yapılan ödeme. Silinmez, iptal edilir. Peşin alışta alışla birlikte yazılır ve
 * alışa bağlıdır ({@code purchaseId}); sonradan yapılan ödeme bağlanmaz, en eski vadeli
 * borçtan düşülür (bkz. {@link PayablesService}).
 */
@Entity
@Table(name = "supplier_payment")
public class SupplierPayment extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private Long supplierId;

    @Column(name = "purchase_id", updatable = false)
    private Long purchaseId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 16)
    private PaymentMethod method;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "paid_at", nullable = false, updatable = false)
    private Instant paidAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PaymentStatus status = PaymentStatus.COMPLETED;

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

    protected SupplierPayment() {
    }

    SupplierPayment(Long supplierId, Long purchaseId, PaymentMethod method, BigDecimal amount, Instant paidAt,
            String note, UUID requestId, Long createdBy) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Ödeme tutarı sıfırdan büyük olmalı");
        }
        this.supplierId = supplierId;
        this.purchaseId = purchaseId;
        this.method = method;
        this.amount = amount;
        this.paidAt = paidAt;
        this.note = note;
        this.requestId = requestId;
        this.createdBy = createdBy;
    }

    void cancel(long userId, Instant when, String reason) {
        this.status = PaymentStatus.CANCELLED;
        this.cancelledBy = userId;
        this.cancelledAt = when;
        this.cancelReason = reason;
    }

    public boolean isCancelled() {
        return status == PaymentStatus.CANCELLED;
    }

    /** Alışla birlikte (peşin) yapılan ödeme; alış iptal edilerek geri alınır. */
    public boolean isWithPurchase() {
        return purchaseId != null;
    }

    public Long getId() {
        return id;
    }

    public Long getSupplierId() {
        return supplierId;
    }

    public Long getPurchaseId() {
        return purchaseId;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getNote() {
        return note;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

}
