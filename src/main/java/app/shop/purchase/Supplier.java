package app.shop.purchase;

import java.time.Instant;

import app.shop.common.SearchText;
import app.shop.tenancy.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** Tedarikçi (toptancı, distribütör). Dükkânın ona borcu alışlardan doğar, ödemelerle azalır. */
@Entity
@Table(name = "supplier")
public class Supplier extends TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    /** Arama için sadeleştirilmiş ad; {@link #setName} ile birlikte güncellenir. */
    @Column(name = "name_search", nullable = false)
    private String nameSearch;

    /** İsteğe bağlı; 10 hane saklanır (bkz. {@code PhoneNumbers}). */
    @Column(length = 10)
    private String phone;

    @Column(name = "tax_no", length = 11)
    private String taxNo;

    @Column(name = "tax_office")
    private String taxOffice;

    /** Varsayılan vade (gün); yeni alışın vade tarihi fatura tarihi + bu kadar gün gelir. */
    @Column(name = "payment_term_days", nullable = false)
    private int paymentTermDays;

    private String note;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Supplier() {
    }

    Supplier(String name) {
        setName(name);
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    void setName(String name) {
        this.name = name.strip();
        this.nameSearch = SearchText.fold(name);
    }

    public String getPhone() {
        return phone;
    }

    void setPhone(String phone) {
        this.phone = phone;
    }

    public String getTaxNo() {
        return taxNo;
    }

    void setTaxNo(String taxNo) {
        this.taxNo = taxNo;
    }

    public String getTaxOffice() {
        return taxOffice;
    }

    void setTaxOffice(String taxOffice) {
        this.taxOffice = taxOffice;
    }

    public int getPaymentTermDays() {
        return paymentTermDays;
    }

    void setPaymentTermDays(int paymentTermDays) {
        this.paymentTermDays = paymentTermDays;
    }

    public String getNote() {
        return note;
    }

    void setNote(String note) {
        this.note = note;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

}
