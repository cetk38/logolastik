package app.shop.ledger;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import app.shop.customer.Customer;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bakiye sorguları. Bakiye (iptal edilmemiş satışlar − iptal edilmemiş tahsilatlar) tek SQL
 * ifadesinde hesaplanır: iki toplam aynı anlık görüntüden okunur, araya giren bir kayıt
 * yalnızca birine yansıyıp bakiyeyi kaydırmaz.
 *
 * <p>{@code @Transactional}: işlem dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS
 * yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface LedgerRepository extends Repository<Customer, Long> {

    /** Müşterinin bakiyesi; müşteri yoksa (ya da başka dükkânınsa) boş. */
    @Query("""
            select (select coalesce(sum(s.totalGross), 0) from Sale s
                    where s.customerId = c.id and s.status = app.shop.sale.SaleStatus.COMPLETED)
                 - (select coalesce(sum(p.amount), 0) from Payment p
                    where p.customerId = c.id and p.status = app.shop.payment.PaymentStatus.COMPLETED)
            from Customer c
            where c.id = :customerId
            """)
    Optional<BigDecimal> balanceOf(@Param("customerId") long customerId);

    /**
     * Borcu olan müşteriler: her satır {@code [id, fullName, phone, bakiye]}. Sıralama
     * çağıranındır (Türkçe alfabe).
     */
    @Query("""
            select c.id, c.fullName, c.phone,
                   (select coalesce(sum(s.totalGross), 0) from Sale s
                    where s.customerId = c.id and s.status = app.shop.sale.SaleStatus.COMPLETED)
                 - (select coalesce(sum(p.amount), 0) from Payment p
                    where p.customerId = c.id and p.status = app.shop.payment.PaymentStatus.COMPLETED)
            from Customer c
            where (select coalesce(sum(s.totalGross), 0) from Sale s
                   where s.customerId = c.id and s.status = app.shop.sale.SaleStatus.COMPLETED)
                > (select coalesce(sum(p.amount), 0) from Payment p
                   where p.customerId = c.id and p.status = app.shop.payment.PaymentStatus.COMPLETED)
            """)
    List<Object[]> debtorRows();

}
