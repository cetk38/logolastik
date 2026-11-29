package app.shop.product;

import java.util.Optional;
import java.util.UUID;

import app.shop.common.NotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

    private final ProductRepository products;

    ProductService(ProductRepository products) {
        this.products = products;
    }

    /** @throws NotFoundException ürün yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public Product get(long id) {
        return products.findById(id).orElseThrow(NotFoundException::new);
    }

    /** Ürünü stoksuz açar; açılış adedi {@link StockService#open} ile ayrı bir hareket olarak yazılır. */
    @Transactional
    public long create(ProductData data) {
        return create(data, null);
    }

    /**
     * @param requestId kaydı açan formun istek kimliği ya da {@code null}; dükkân içinde
     *        benzersizdir, aynı kimlikle ikinci ürün açılamaz
     */
    @Transactional
    public long create(ProductData data, UUID requestId) {
        Product product = new Product(data.kind(), data.name(), data.brand(), requestId);
        apply(product, data);
        return products.saveAndFlush(product).getId();
    }

    /** Aynı formdan daha önce açılmış ürün; yoksa boş. */
    @Transactional(readOnly = true)
    public Optional<Product> findByRequestId(UUID requestId) {
        return requestId == null ? Optional.empty() : products.findByRequestId(requestId);
    }

    /**
     * Ürün bilgilerini günceller. Tür ve stok adedi değişmez.
     *
     * @throws NotFoundException ürün yoksa ya da başka dükkâna aitse
     */
    @Transactional
    public void update(long id, ProductData data, boolean active) {
        Product product = get(id);
        product.describe(data.name(), data.brand());
        apply(product, data);
        product.setActive(active);
    }

    private static void apply(Product product, ProductData data) {
        product.setSalePriceGross(data.salePriceGross());
        product.setVatRate(data.vatRate());
        product.setPurchasePriceGross(data.purchasePriceGross());
        product.setMinQuantity(data.minQuantity());
        product.setShelfCode(data.shelfCode());
    }

}
