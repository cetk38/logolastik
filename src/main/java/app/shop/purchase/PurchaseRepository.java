package app.shop.purchase;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/** Bkz. {@code CustomerRepository}: işlem dışında sorgu kiracı bağlamı taşımaz. */
@Transactional(readOnly = true)
public interface PurchaseRepository extends JpaRepository<Purchase, Long> {

    Optional<Purchase> findByRequestId(UUID requestId);

    List<Purchase> findAllByOrderByInvoiceDateDescIdDesc(Limit limit);

    List<Purchase> findBySupplierIdOrderByInvoiceDateAscIdAsc(Long supplierId);

    List<Purchase> findByStatusOrderByDueDateAscInvoiceDateAscIdAsc(PurchaseStatus status);

}
