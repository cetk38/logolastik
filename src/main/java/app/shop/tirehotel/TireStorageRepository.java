package app.shop.tirehotel;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional}: türetilmiş sorgu yöntemleri kendiliğinden işlem açmaz. İşlem
 * dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface TireStorageRepository extends JpaRepository<TireStorage, Long> {

    Optional<TireStorage> findByLabelToken(String labelToken);

    Optional<TireStorage> findByRequestId(UUID requestId);

    List<TireStorage> findByCustomerIdAndStatusOrderByCheckedInAtDescIdDesc(Long customerId, StorageStatus status);

    List<TireStorage> findByShelfCodeAndStatusOrderByIdDesc(String shelfCode, StorageStatus status);

}
