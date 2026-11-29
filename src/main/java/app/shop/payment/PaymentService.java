package app.shop.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentService {

    private final PaymentRepository payments;

    PaymentService(PaymentRepository payments) {
        this.payments = payments;
    }

    /**
     * Satış anında alınan parayı yazar. Satışla aynı işlem içinde çağrılır.
     *
     * @param customerId satışın müşterisi ya da {@code null} (perakende satış)
     * @param amount alınan tutar; sıfırdan büyük olmalı
     */
    @Transactional
    public void recordForSale(long saleId, Long customerId, PaymentMethod method, BigDecimal amount, Instant paidAt,
            long actorId) {
        payments.save(new Payment(customerId, saleId, method, amount, paidAt, null, actorId));
    }

    /**
     * Satış iptal edildiğinde ona bağlı tahsilatları iptal eder. Satış iptaliyle aynı işlem
     * içinde çağrılır; kayıtlar silinmez.
     */
    @Transactional
    public void cancelForSale(long saleId, long actorId, Instant when) {
        payments.findBySaleIdOrderById(saleId).forEach(payment -> payment.cancel(actorId, when));
    }

    /** Satışa bağlı tahsilatlar (iptal edilenler dahil), yazılış sırasıyla. */
    @Transactional(readOnly = true)
    public List<Payment> forSale(long saleId) {
        return payments.findBySaleIdOrderById(saleId);
    }

    /** Verilen satışlara bağlı tahsilatlar, satış kimliğine göre. */
    @Transactional(readOnly = true)
    public Map<Long, List<Payment>> forSales(Collection<Long> saleIds) {
        if (saleIds.isEmpty()) {
            return Map.of();
        }
        return payments.findBySaleIdInOrderById(saleIds).stream().collect(Collectors.groupingBy(Payment::getSaleId));
    }

}
