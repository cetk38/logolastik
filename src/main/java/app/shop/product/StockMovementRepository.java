package app.shop.product;

import java.util.List;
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
public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    /** En yeni hareket en üstte. */
    List<StockMovement> findByProductIdOrderByIdDesc(Long productId, Limit limit);

    /** Bu istek kimliğiyle daha önce hareket yazılmış mı (tekrar koruması). */
    boolean existsByRequestId(UUID requestId);

    /** Ürünün tüm hareketlerinin toplamı; her zaman {@code product.quantity} değerine eşit olmalıdır. */
    @Query("select coalesce(sum(m.quantity), 0) from StockMovement m where m.productId = :productId")
    long sumQuantity(@Param("productId") Long productId);

}
