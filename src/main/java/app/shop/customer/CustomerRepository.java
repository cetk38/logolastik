package app.shop.customer;

import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional}: türetilmiş sorgu yöntemleri kendiliğinden işlem açmaz. İşlem
 * dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface CustomerRepository extends JpaRepository<Customer, Long> {

    List<Customer> findAllByOrderByCreatedAtDescIdDesc(Limit limit);

    /** @param phone saklama biçiminde telefon (bkz. {@code PhoneNumbers#normalize}) */
    List<Customer> findByPhoneOrderByFullName(String phone);

}
