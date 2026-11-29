package app.shop.web.stock;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import app.shop.common.SearchText;
import app.shop.product.Product;
import app.shop.product.ProductData;
import app.shop.product.ProductKind;
import app.shop.product.ProductService;
import app.shop.product.StockService;
import app.shop.tire.Season;
import app.shop.tire.TireData;
import app.shop.tire.TireService;
import app.shop.tire.TireSize;
import app.shop.tire.TireSpec;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stok ekranlarının ürünü ve lastik bilgisini birlikte kullanan işleri: arama (ebat,
 * mevsim, ad) ve ürünü lastik bilgisi ve açılış stoğuyla birlikte kaydetme.
 *
 * <p>Ürün çekirdeği ({@code app.shop.product}) lastiği bilmez; ikisini burası birleştirir.
 */
@Service
public class StockCatalog {

    /** Bir aramada gösterilen en çok ürün sayısı. */
    public static final int PAGE_SIZE = 50;

    private final EntityManager entityManager;
    private final ProductService products;
    private final TireService tires;
    private final StockService stock;

    StockCatalog(EntityManager entityManager, ProductService products, TireService tires, StockService stock) {
        this.entityManager = entityManager;
        this.products = products;
        this.tires = tires;
        this.stock = stock;
    }

    /**
     * Ürün arar. Ebat hangi yazımla girilirse girilsin aynı sonucu verir; ebadın yanındaki
     * kelimeler süzgeçtir. Tüm ölçütler birlikte sağlanmalıdır.
     */
    @Transactional(readOnly = true)
    public Result search(Criteria criteria) {
        // Düz SQL değil JPQL: Hibernate her tabloya tenant_id koşulunu kendisi ekler.
        StringBuilder jpql = new StringBuilder("select p from Product p where 1 = 1");
        Map<String, Object> parameters = new LinkedHashMap<>();

        if (!criteria.includeInactive()) {
            jpql.append(" and p.active = true");
        }
        if (criteria.kind() != null) {
            jpql.append(" and p.kind = :kind");
            parameters.put("kind", criteria.kind());
        }
        if (criteria.lowOnly()) {
            jpql.append(" and p.kind <> :service and p.quantity <= p.minQuantity");
            parameters.put("service", ProductKind.SERVICE);
        }

        TireSize size = criteria.query().size();
        Season typedSeason = criteria.query().season();
        // Ebadın yanına yazılan mevsim kesin süzgeçtir ve süzgeç düğmesinden önce gelir.
        Season season = size != null && typedSeason != null ? typedSeason : criteria.season();
        if (size == null && typedSeason != null) {
            // Ebat yokken mevsim kelimesi ("kışlık") o mevsimin lastiklerini getirir ama adında
            // bu kelime geçen hizmet ya da ürünü de dışlamaz ("Kışlık lastik takma").
            jpql.append(" and (exists (select 1 from TireSpec ts where ts.productId = p.id and ts.season = :typedSeason)"
                    + " or p.nameSearch like :seasonWord escape '\\')");
            parameters.put("typedSeason", typedSeason);
            parameters.put("seasonWord", "%" + SearchText.escapeLike(criteria.query().seasonWord()) + "%");
        }
        if (size != null || season != null) {
            jpql.append(" and exists (select 1 from TireSpec t where t.productId = p.id");
            if (size != null) {
                jpql.append(" and t.width = :width and t.aspectRatio = :aspectRatio and t.rim = :rim");
                parameters.put("width", size.width());
                parameters.put("aspectRatio", size.aspectRatio());
                parameters.put("rim", size.rim());
            }
            if (season != null) {
                jpql.append(" and t.season = :season");
                parameters.put("season", season);
            }
            jpql.append(")");
        }

        List<String> terms = criteria.query().terms();
        for (int i = 0; i < terms.size(); i++) {
            jpql.append(" and p.nameSearch like :term").append(i).append(" escape '\\'");
            parameters.put("term" + i, "%" + SearchText.escapeLike(terms.get(i)) + "%");
        }
        jpql.append(" order by p.name, p.id");

        TypedQuery<Product> query = entityManager.createQuery(jpql.toString(), Product.class);
        parameters.forEach(query::setParameter);
        List<Product> found = query.setMaxResults(PAGE_SIZE + 1).getResultList();

        boolean hasMore = found.size() > PAGE_SIZE;
        List<Product> page = hasMore ? found.subList(0, PAGE_SIZE) : found;
        Map<Long, TireSpec> specs = tires.findAll(page.stream().map(Product::getId).toList());

        List<Item> items = page.stream()
                .map(product -> {
                    TireSpec spec = specs.get(product.getId());
                    return new Item(product.getId(), product.getName(), product.getKind(),
                            spec == null ? null : spec.getSeason(), product.getShelfCode(), product.getQuantity(),
                            product.isLow(), product.tracksStock(), product.getSalePriceGross(), product.isActive());
                })
                .toList();
        return new Result(items, hasMore);
    }

    /**
     * Ürünü, lastikse lastik bilgisiyle ve açılış stoğuyla birlikte tek işlemde kaydeder.
     *
     * @param tire lastik bilgisi; ürün lastik değilse {@code null}
     * @param openingQuantity rafta şu an bulunan adet; 0 ise hareket yazılmaz
     * @param actorId kaydı yapan kullanıcı
     */
    @Transactional
    public long create(ProductData product, TireData tire, int openingQuantity, long actorId) {
        return create(product, tire, openingQuantity, actorId, null).productId();
    }

    /**
     * Ürün kaydı, tekrar korumasıyla. Ekrandan gelen kayıtlar bunu kullanır: aynı form iki
     * kez gönderilirse ikinci ürün ve ikinci açılış stoğu yazılmaz, ilk açılan ürün döner.
     *
     * @param requestId formun istek kimliği; {@code null} ise tekrar koruması yapılmaz
     */
    @Transactional
    public Created create(ProductData product, TireData tire, int openingQuantity, long actorId, UUID requestId) {
        Optional<Product> existing = products.findByRequestId(requestId);
        if (existing.isPresent()) {
            return new Created(existing.get().getId(), true);
        }
        long productId = products.create(product, requestId);
        if (tire != null) {
            tires.save(productId, tire);
        }
        if (openingQuantity != 0) {
            stock.open(productId, openingQuantity, actorId);
        }
        return new Created(productId, false);
    }

    /** Aynı anda gelen eş istekte veritabanı kuralına takılan kayıt: ilk açılan ürünü bulur. */
    @Transactional(readOnly = true)
    public Optional<Long> findCreated(UUID requestId) {
        return products.findByRequestId(requestId).map(Product::getId);
    }

    /** Ürünü ve lastikse lastik bilgisini günceller. Stok adedi buradan değişmez. */
    @Transactional
    public void update(long productId, ProductData product, TireData tire, boolean active) {
        products.update(productId, product, active);
        if (tire != null) {
            tires.save(productId, tire);
        }
    }

    /**
     * @param query arama kutusuna yazılan metnin ayrıştırılmış hâli
     * @param kind tür süzgeci ya da {@code null}
     * @param season mevsim süzgeci ya da {@code null}
     * @param lowOnly yalnızca azalanlar
     * @param includeInactive pasif ürünler de gösterilsin mi
     */
    public record Criteria(StockQuery query, ProductKind kind, Season season, boolean lowOnly,
            boolean includeInactive) {
    }

    /** @param duplicate bu istek daha önce işlenmişti; yeni kayıt yazılmadı */
    public record Created(long productId, boolean duplicate) {
    }

    /** @param hasMore gösterilenden fazla sonuç var; aramayı daraltmak gerekir */
    public record Result(List<Item> items, boolean hasMore) {
    }

    /** @param season lastik değilse {@code null} */
    public record Item(long id, String name, ProductKind kind, Season season, String shelfCode, int quantity,
            boolean low, boolean tracksStock, BigDecimal salePriceGross, boolean active) {
    }

}
