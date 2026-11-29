package app.shop.tire;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TireService {

    private final TireSpecRepository specs;

    TireService(TireSpecRepository specs) {
        this.specs = specs;
    }

    /**
     * Lastiğin ürün adı: marka, desen, ebat ve endekslerden üretilir, ör.
     * {@code "Lassa Snoways 4 205/55 R16 91H"}. Usta adı ayrıca yazmaz.
     */
    public static String productName(String brand, TireData data) {
        StringBuilder name = new StringBuilder(brand);
        if (data.pattern() != null) {
            name.append(' ').append(data.pattern());
        }
        name.append(' ').append(data.size().format());
        String indexes = (data.loadIndex() == null ? "" : data.loadIndex())
                + (data.speedIndex() == null ? "" : data.speedIndex());
        if (!indexes.isEmpty()) {
            name.append(' ').append(indexes);
        }
        return name.toString();
    }

    /** Ürünün lastik bilgilerini yazar; varsa günceller. */
    @Transactional
    public void save(long productId, TireData data) {
        specs.findById(productId).ifPresentOrElse(
                existing -> existing.apply(data),
                () -> specs.save(new TireSpec(productId, data)));
    }

    @Transactional(readOnly = true)
    public Optional<TireSpec> find(long productId) {
        return specs.findById(productId);
    }

    /** Verilen ürünlerden lastik olanların bilgileri, ürün kimliğine göre. */
    @Transactional(readOnly = true)
    public Map<Long, TireSpec> findAll(Collection<Long> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return specs.findByProductIdIn(productIds).stream()
                .collect(Collectors.toMap(TireSpec::getProductId, Function.identity()));
    }

}
