package app.shop.tire;

import java.math.BigDecimal;
import java.time.Instant;

import app.shop.tenancy.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Bir ürünün lastiğe özgü bilgileri (ebat, desen, endeksler, mevsim). Ürün çekirdeği
 * ({@code app.shop.product}) sektörden bağımsız kalsın diye ayrı tabloda durur; kimliği
 * ürünün kimliğidir.
 */
@Entity
@Table(name = "tire_spec")
public class TireSpec extends TenantOwnedEntity {

    @Id
    @Column(name = "product_id")
    private Long productId;

    private String pattern;

    @Column(nullable = false)
    private int width;

    @Column(name = "aspect_ratio", nullable = false)
    private int aspectRatio;

    @Column(nullable = false, precision = 3, scale = 1)
    private BigDecimal rim;

    @Column(name = "load_index", length = 10)
    private String loadIndex;

    @Column(name = "speed_index", length = 3)
    private String speedIndex;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Season season;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TireSpec() {
    }

    TireSpec(Long productId, TireData data) {
        this.productId = productId;
        apply(data);
    }

    void apply(TireData data) {
        this.pattern = data.pattern();
        this.width = data.size().width();
        this.aspectRatio = data.size().aspectRatio();
        this.rim = data.size().rim();
        this.loadIndex = data.loadIndex();
        this.speedIndex = data.speedIndex();
        this.season = data.season();
    }

    public Long getProductId() {
        return productId;
    }

    public String getPattern() {
        return pattern;
    }

    public TireSize getSize() {
        return new TireSize(width, aspectRatio, rim);
    }

    public String getLoadIndex() {
        return loadIndex;
    }

    public String getSpeedIndex() {
        return speedIndex;
    }

    public Season getSeason() {
        return season;
    }

}
