package app.shop.purchase;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import app.shop.payment.PaymentStatus;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/** Bkz. {@code CustomerRepository}: işlem dışında sorgu kiracı bağlamı taşımaz. */
@Transactional(readOnly = true)
public interface SupplierPaymentRepository extends JpaRepository<SupplierPayment, Long> {

    Optional<SupplierPayment> findByRequestId(UUID requestId);

    List<SupplierPayment> findBySupplierIdOrderByPaidAtAscIdAsc(Long supplierId);

    List<SupplierPayment> findByPurchaseIdAndStatus(Long purchaseId, PaymentStatus status);

    List<SupplierPayment> findByStatus(PaymentStatus status);

}
