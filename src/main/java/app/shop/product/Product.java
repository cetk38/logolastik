package app.shop.product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import app.shop.common.SearchText;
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

/** Satılan şey: lastik, hizmet ya da başka bir ürün. Sektöre özgü bilgi burada tutulmaz. */
@Entity
@Table(name = "product")
public class Product extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Kayıttan sonra değişmez. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 16)
    private ProductKind kind;

    @Column(nullable = false)
    private String name;

    /** Arama için sadeleştirilmiş ad ve marka; {@link #describe} ile birlikte güncellenir. */
    @Column(name = "name_search", nullable = false)
    private String nameSearch;

    private String brand;

    @Column(nullable = false)
    private boolean active = true;

    /** KDV dahil satış fiyatı. */
    @Column(name = "sale_price_gross", nullable = false, precision = 12, scale = 2)
    private BigDecimal salePriceGross;

    /** Yüzde olarak KDV oranı, ör. 20.00. */
    @Column(name = "vat_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal vatRate;

    /** Son alış fiyatı (KDV dahil); isteğe bağlı. */
    @Column(name = "purchase_price_gross", precision = 12, scale = 2)
    private BigDecimal purchasePriceGross;

    /**
     * Stok adedi. Salt okunur: yalnızca stok hareketi eklendiğinde veritabanı günceller
     * (bkz. V4 göçü ve {@link StockService}). Eksiye düşebilir.
     */
    @Column(nullable = false, insertable = false, updatable = false)
    private int quantity;

    @Column(name = "min_quantity", nullable = false)
    private int minQuantity;

    @Column(name = "shelf_code", length = 30)
    private String shelfCode;

    /** Kaydı açan formun istek kimliği; aynı form iki kez gönderilirse ikinci ürün açılmaz. */
    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Product() {
    }

    public Product(ProductKind kind, String name, String brand) {
        this(kind, name, brand, null);
    }

    public Product(ProductKind kind, String name, String brand, UUID requestId) {
        this.kind = kind;
        this.requestId = requestId;
        describe(name, brand);
    }

    /** Adı ve markayı, arama metniyle birlikte günceller. */
    public void describe(String name, String brand) {
        this.name = name.strip();
        this.brand = brand;
        String searchable = brand == null ? name : name + " " + brand;
        this.nameSearch = SearchText.fold(searchable);
    }

    /** Hizmette stok tutulmaz. */
    public boolean tracksStock() {
        return kind != ProductKind.SERVICE;
    }

    /** Stok asgari adede indi mi? Hizmet için her zaman {@code false}. */
    public boolean isLow() {
        return tracksStock() && quantity <= minQuantity;
    }

    public Long getId() {
        return id;
    }

    public ProductKind getKind() {
        return kind;
    }

    public String getName() {
        return name;
    }

    public String getBrand() {
        return brand;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public BigDecimal getSalePriceGross() {
        return salePriceGross;
    }

    public void setSalePriceGross(BigDecimal salePriceGross) {
        this.salePriceGross = salePriceGross;
    }

    public BigDecimal getVatRate() {
        return vatRate;
    }

    public void setVatRate(BigDecimal vatRate) {
        this.vatRate = vatRate;
    }

    public BigDecimal getPurchasePriceGross() {
        return purchasePriceGross;
    }

    public void setPurchasePriceGross(BigDecimal purchasePriceGross) {
        this.purchasePriceGross = purchasePriceGross;
    }

    public int getQuantity() {
        return quantity;
    }

    public int getMinQuantity() {
        return minQuantity;
    }

    public void setMinQuantity(int minQuantity) {
        this.minQuantity = minQuantity;
    }

    public String getShelfCode() {
        return shelfCode;
    }

    public void setShelfCode(String shelfCode) {
        this.shelfCode = shelfCode;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

}
