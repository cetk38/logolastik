package app.shop.vehicle;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional}: türetilmiş sorgu yöntemleri kendiliğinden işlem açmaz. İşlem
 * dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface VehicleRepository extends JpaRepository<Vehicle, Long> {

    /** @param plate saklama biçiminde plaka (bkz. {@link Plate#normalize}) */
    Optional<Vehicle> findByPlate(String plate);

    List<Vehicle> findByCustomerIdOrderByPlate(Long customerId);

    List<Vehicle> findByCustomerIdInOrderByPlate(Collection<Long> customerIds);

}
