package app.shop.tenant;

import java.time.Instant;
import java.time.LocalDate;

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

/** Dükkân (kiracı). */
@Entity
@Table(name = "tenant")
public class Tenant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(length = 20)
    private String phone;

    private String city;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TenantStatus status = TenantStatus.ACTIVE;

    @Column(name = "subscription_ends_on", nullable = false)
    private LocalDate subscriptionEndsOn;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Tenant() {
    }

    public Tenant(String name, String phone, String city, LocalDate subscriptionEndsOn) {
        this.name = name;
        this.phone = phone;
        this.city = city;
        this.subscriptionEndsOn = subscriptionEndsOn;
    }

    /**
     * Salt okunur mu: askıdaysa ya da abonelik süresi geçtiyse. Bitiş günü dahildir; ertesi
     * gün (İstanbul saatiyle) salt okunur olur.
     *
     * @param today İstanbul saatiyle bugün
     */
    public boolean isReadOnly(LocalDate today) {
        return status == TenantStatus.SUSPENDED || today.isAfter(subscriptionEndsOn);
    }

    public void setSubscriptionEndsOn(LocalDate subscriptionEndsOn) {
        this.subscriptionEndsOn = subscriptionEndsOn;
    }

    public void setStatus(TenantStatus status) {
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getPhone() {
        return phone;
    }

    public String getCity() {
        return city;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public LocalDate getSubscriptionEndsOn() {
        return subscriptionEndsOn;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

}
