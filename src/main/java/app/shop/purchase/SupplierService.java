package app.shop.purchase;

import java.util.List;

import app.shop.common.NotFoundException;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Tedarikçi kartları. Tedarikçiye borç {@link PayablesService} ile hesaplanır. */
@Service
public class SupplierService {

    private final SupplierRepository suppliers;
    private final EntityManager entityManager;

    SupplierService(SupplierRepository suppliers, EntityManager entityManager) {
        this.suppliers = suppliers;
        this.entityManager = entityManager;
    }

    /** @throws NotFoundException tedarikçi yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public Supplier get(long id) {
        return suppliers.findById(id).orElseThrow(NotFoundException::new);
    }

    /**
     * Tedarikçiyi işlemin sonuna kadar kilitler. Tedarikçiye borcu değiştiren işlemler (alış,
     * alış iptali, ödeme, ödeme iptali) aynı tedarikçi için sıraya girer; böylece borç denetimi
     * eşzamanlı bir işlemin yarım hâlini görmez.
     *
     * @throws NotFoundException tedarikçi yoksa ya da başka dükkâna aitse
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Supplier lock(long id) {
        Supplier supplier = get(id);
        entityManager.refresh(supplier, LockModeType.PESSIMISTIC_WRITE);
        return supplier;
    }

    /** Bütün tedarikçiler, ada göre. */
    @Transactional(readOnly = true)
    public List<Supplier> all() {
        return suppliers.findAllByOrderByNameSearchAscIdAsc();
    }

    @Transactional
    public long create(SupplierData data) {
        Supplier supplier = new Supplier(data.name());
        apply(supplier, data);
        return suppliers.save(supplier).getId();
    }

    /** @throws NotFoundException tedarikçi yoksa ya da başka dükkâna aitse */
    @Transactional
    public void update(long id, SupplierData data) {
        Supplier supplier = get(id);
        supplier.setName(data.name());
        apply(supplier, data);
    }

    private static void apply(Supplier supplier, SupplierData data) {
        if (data.paymentTermDays() < 0 || data.paymentTermDays() > 365) {
            throw new IllegalArgumentException("Vade 0 ile 365 gün arasında olmalı");
        }
        supplier.setPhone(data.phone());
        supplier.setTaxNo(data.taxNo());
        supplier.setTaxOffice(data.taxOffice());
        supplier.setPaymentTermDays(data.paymentTermDays());
        supplier.setNote(data.note());
    }

}
