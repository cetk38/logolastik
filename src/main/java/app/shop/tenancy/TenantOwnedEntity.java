package app.shop.tenancy;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;

import org.hibernate.annotations.TenantId;

/**
 * Bir dükkâna ait iş verisinin ortak tabanı.
 *
 * <p>{@code @TenantId} sayesinde Hibernate bu varlıklara giden her sorguya
 * {@code tenant_id = ?} koşulunu kendisi ekler ve yeni kayıtta sütunu geçerli dükkânla
 * doldurur. Değer {@link TenantContext} üzerinden oturumdaki kullanıcıdan gelir; kod
 * içinde elle atanmaz. Veritabanındaki RLS bunun üstüne ikinci emniyettir.
 *
 * <p>Düz SQL (native query) bu süzgeçten geçmez; iş tablolarına düz SQL yazma.
 */
@MappedSuperclass
public abstract class TenantOwnedEntity {

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    public Long getTenantId() {
        return tenantId;
    }

}
