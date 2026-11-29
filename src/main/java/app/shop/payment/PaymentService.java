package app.shop.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import app.shop.common.NotFoundException;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tahsilat kayıtları. Satışla alınan para satışla aynı işlemde yazılır ve satış iptal
 * edilince iptal edilir. Satıştan bağımsız tahsilatı (veresiye borcuna karşı) borç
 * denetimiyle birlikte {@code LedgerService} yazar; burada yalnızca kayıt işlemleri durur.
 */
@Service
public class PaymentService {

    private final PaymentRepository payments;
    private final EntityManager entityManager;

    PaymentService(PaymentRepository payments, EntityManager entityManager) {
        this.payments = payments;
        this.entityManager = entityManager;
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
        payments.save(new Payment(customerId, saleId, method, amount, paidAt, null, actorId, null));
    }

    /**
     * Satıştan bağımsız tahsilatı yazar. Borç denetimi çağıranındır ({@code LedgerService}).
     *
     * @return yazılan tahsilatın kimliği
     */
    @Transactional
    public long recordCollection(long customerId, PaymentMethod method, BigDecimal amount, String note,
            UUID requestId, long actorId) {
        return payments.save(new Payment(customerId, null, method, amount, Instant.now(), note, actorId, requestId))
                .getId();
    }

    /**
     * Satıştan bağımsız tahsilatı iptal eder; kayıt silinmez, neden saklanır.
     *
     * @return iptal edildiyse {@code true}; zaten iptalse {@code false} (ikinci kez işlenmez)
     * @throws NotFoundException tahsilat yoksa ya da başka dükkâna aitse
     * @throws IllegalArgumentException neden boşsa ya da tahsilat bir satışla alındıysa (o para
     *         satış iptal edilerek geri alınır)
     */
    @Transactional
    public boolean cancelCollection(long paymentId, String reason, long actorId) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("İptalin nedeni boş olamaz");
        }
        Payment payment = get(paymentId);
        if (!payment.isCollection()) {
            throw new IllegalArgumentException("Satışla alınan para satış iptal edilerek geri alınır");
        }
        // Kilit: aynı anda gelen iki iptalden ikincisi, ilki bitince tahsilatı iptal edilmiş görür.
        entityManager.refresh(payment, LockModeType.PESSIMISTIC_WRITE);
        if (payment.isCancelled()) {
            return false;
        }
        payment.cancel(actorId, Instant.now(), reason.strip());
        return true;
    }

    /** @throws NotFoundException tahsilat yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public Payment get(long id) {
        return payments.findById(id).orElseThrow(NotFoundException::new);
    }

    /** Aynı formdan daha önce kaydedilmiş tahsilat; yoksa boş. */
    @Transactional(readOnly = true)
    public Optional<Payment> findByRequestId(UUID requestId) {
        return requestId == null ? Optional.empty() : payments.findByRequestId(requestId);
    }

    /**
     * Satış iptal edildiğinde ona bağlı tahsilatları iptal eder. Satış iptaliyle aynı işlem
     * içinde çağrılır; kayıtlar silinmez.
     */
    @Transactional
    public void cancelForSale(long saleId, long actorId, Instant when) {
        payments.findBySaleIdOrderById(saleId).forEach(payment -> payment.cancel(actorId, when, null));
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
