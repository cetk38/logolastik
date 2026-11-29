package app.shop.payment;

import java.math.BigDecimal;
import java.time.Instant;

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

    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
    }

    Payment(Long customerId, Long saleId, PaymentMethod method, BigDecimal amount, Instant paidAt, String note,
            Long createdBy) {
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
    }

    /** Tahsilatı iptal eder; zaten iptalse bir şey yapmaz. */
    void cancel(long userId, Instant when) {
        if (status == PaymentStatus.CANCELLED) {
            return;
        }
        this.status = PaymentStatus.CANCELLED;
        this.cancelledBy = userId;
        this.cancelledAt = when;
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

}
