package app.shop.purchase;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/** Bkz. {@code CustomerRepository}: işlem dışında sorgu kiracı bağlamı taşımaz. */
@Transactional(readOnly = true)
public interface PurchaseItemRepository extends JpaRepository<PurchaseItem, Long> {

    List<PurchaseItem> findByPurchaseIdOrderByLineNo(Long purchaseId);

}
