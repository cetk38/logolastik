package app.shop.sale;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional}: türetilmiş sorgu yöntemleri kendiliğinden işlem açmaz. İşlem
 * dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface SaleItemRepository extends JpaRepository<SaleItem, Long> {

    List<SaleItem> findBySaleIdOrderByLineNo(Long saleId);

}
