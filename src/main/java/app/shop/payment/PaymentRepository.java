package app.shop.payment;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional}: türetilmiş sorgu yöntemleri kendiliğinden işlem açmaz. İşlem
 * dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    List<Payment> findBySaleIdOrderById(Long saleId);

    List<Payment> findBySaleIdInOrderById(Collection<Long> saleIds);

    /** Aynı formdan daha önce kaydedilmiş tahsilat (tekrar koruması). */
    Optional<Payment> findByRequestId(UUID requestId);

    /** Müşterinin tahsilatları (iptal edilenler dahil), en yenisi önce. */
    List<Payment> findByCustomerIdOrderByPaidAtDescIdDesc(Long customerId, Limit limit);

}
