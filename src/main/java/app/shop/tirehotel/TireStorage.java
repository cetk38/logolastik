package app.shop.tirehotel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import app.shop.tenancy.TenantOwnedEntity;
import app.shop.tire.Season;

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
 * Emanet lastik takımı. Müşteri, araç, numara ve etiket kimliği sonradan değişmez (veritabanı
 * kullanıcısının bu sütunlara güncelleme yetkisi yoktur); rafta dururken bilgileri
 * düzeltilebilir, teslim edildikten sonra kayıt bir daha değişmez.
 */
@Entity
@Table(name = "tire_storage")
public class TireStorage extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "storage_no", nullable = false, updatable = false)
    private long storageNo;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Column(name = "vehicle_id", nullable = false, updatable = false)
    private Long vehicleId;

    @Column(name = "shelf_code", nullable = false, length = 20)
    private String shelfCode;

    @Column(name = "tire_size", nullable = false, length = 30)
    private String tireSize;

    @Column(length = 60)
    private String brand;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Season season;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "with_rims", nullable = false)
    private boolean withRims;

    @Column(name = "tread_depth_mm", precision = 3, scale = 1)
    private BigDecimal treadDepthMm;

    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StorageStatus status = StorageStatus.STORED;

    @Column(name = "checked_in_at", nullable = false, updatable = false)
    private Instant checkedInAt;

    @Column(name = "checked_out_at")
    private Instant checkedOutAt;

    @Column(name = "returned_by")
    private Long returnedBy;

    @Column(name = "label_token", nullable = false, updatable = false, length = 32)
    private String labelToken;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TireStorage() {
    }

    TireStorage(long storageNo, long customerId, long vehicleId, StorageData data, String labelToken,
            UUID requestId, long createdBy, Instant checkedInAt) {
        this.storageNo = storageNo;
        this.customerId = customerId;
        this.vehicleId = vehicleId;
        this.labelToken = labelToken;
        this.requestId = requestId;
        this.createdBy = createdBy;
        this.checkedInAt = checkedInAt;
        apply(data);
    }

    /** Rafta duran takımın bilgilerini düzeltir. */
    void apply(StorageData data) {
        if (status != StorageStatus.STORED) {
            throw new IllegalStateException("Teslim edilen emanet değiştirilemez");
        }
        this.shelfCode = data.shelfCode();
        this.tireSize = data.tireSize();
        this.brand = data.brand();
        this.season = data.season();
        this.quantity = data.quantity();
        this.withRims = data.withRims();
        this.treadDepthMm = data.treadDepthMm();
        this.note = data.note();
    }

    void checkOut(long userId, Instant when) {
        this.status = StorageStatus.RETURNED;
        this.returnedBy = userId;
        this.checkedOutAt = when;
    }

    public boolean isReturned() {
        return status == StorageStatus.RETURNED;
    }

    public Long getId() {
        return id;
    }

    public long getStorageNo() {
        return storageNo;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public Long getVehicleId() {
        return vehicleId;
    }

    public String getShelfCode() {
        return shelfCode;
    }

    public String getTireSize() {
        return tireSize;
    }

    public String getBrand() {
        return brand;
    }

    public Season getSeason() {
        return season;
    }

    public int getQuantity() {
        return quantity;
    }

    public boolean isWithRims() {
        return withRims;
    }

    public BigDecimal getTreadDepthMm() {
        return treadDepthMm;
    }

    public String getNote() {
        return note;
    }

    public StorageStatus getStatus() {
        return status;
    }

    public Instant getCheckedInAt() {
        return checkedInAt;
    }

    public Instant getCheckedOutAt() {
        return checkedOutAt;
    }

    public Long getReturnedBy() {
        return returnedBy;
    }

    public String getLabelToken() {
        return labelToken;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

}
