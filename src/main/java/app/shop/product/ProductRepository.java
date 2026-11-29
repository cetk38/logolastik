package app.shop.product;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional}: türetilmiş sorgu yöntemleri kendiliğinden işlem açmaz. İşlem
 * dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface ProductRepository extends JpaRepository<Product, Long> {

    /** Aynı formdan daha önce açılmış ürün (tekrar koruması). */
    Optional<Product> findByRequestId(UUID requestId);

}
