package app.shop.payment;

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
 * Tahsilat: müşteriden alınan para. Mali kayıttır: silinmez, tutarı ve yöntemi sonradan
 * değişmez; yalnızca iptal edilebilir ve kimin ne zaman iptal ettiği saklanır. Veritabanı
 * kullanıcısının bu tabloda yalnızca iptal alanlarını güncelleme yetkisi vardır.
 */
@Entity
@Table(name = "payment")
public class Payment extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", updatable = false)
    private Long customerId;

    /** Yalnızca satış anında alınan parada doludur. */
    @Column(name = "sale_id", updatable = false)
    private Long saleId;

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

    /** Tahsilat formunun istek kimliği (tekrar koruması); satışla alınan parada boştur. */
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

    /** Satıştan bağımsız tahsilatın iptal nedeni; satışla alınan paranın nedeni satıştadır. */
    @Column(name = "cancel_reason")
    private String cancelReason;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
    }

    Payment(Long customerId, Long saleId, PaymentMethod method, BigDecimal amount, Instant paidAt, String note,
            Long createdBy, UUID requestId) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Tahsilat tutarı sıfırdan büyük olmalı");
        }
        this.customerId = customerId;
        this.saleId = saleId;
        this.method = method;
        this.amount = amount;
        this.paidAt = paidAt;
        this.note = note;
        this.createdBy = createdBy;
        this.requestId = requestId;
    }

    /**
     * Tahsilatı iptal eder; zaten iptalse bir şey yapmaz.
     *
     * @param reason iptal nedeni; satışla alınan parada {@code null} (neden satıştadır)
     */
    void cancel(long userId, Instant when, String reason) {
        if (status == PaymentStatus.CANCELLED) {
            return;
        }
        this.status = PaymentStatus.CANCELLED;
        this.cancelledBy = userId;
        this.cancelledAt = when;
        this.cancelReason = reason;
    }

    /** Satıştan bağımsız, müşterinin borcuna karşı alınan tahsilat mı? */
    public boolean isCollection() {
        return saleId == null;
    }

    public boolean isCancelled() {
        return status == PaymentStatus.CANCELLED;
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public Long getSaleId() {
        return saleId;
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

    public UUID getRequestId() {
        return requestId;
    }

}
