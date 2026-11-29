package app.shop.sale;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional}: türetilmiş sorgu yöntemleri kendiliğinden işlem açmaz. İşlem
 * dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface SaleRepository extends JpaRepository<Sale, Long> {

    /** Aynı formdan daha önce kaydedilmiş satış (tekrar koruması). */
    Optional<Sale> findByRequestId(UUID requestId);

    /** Verilen aralıkta ({@code from} dahil, {@code to} hariç) kaydedilen satışlar; en yenisi üstte. */
    @Query("select s from Sale s where s.createdAt >= :from and s.createdAt < :to order by s.id desc")
    List<Sale> findCreatedBetween(@Param("from") Instant from, @Param("to") Instant to);

    /** Müşterinin satışları (iptal edilenler dahil), en yenisi önce. */
    List<Sale> findByCustomerIdOrderByCreatedAtDescIdDesc(Long customerId, Limit limit);

}
