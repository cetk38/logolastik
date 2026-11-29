package app.shop.tirehotel;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import app.shop.common.NotFoundException;
import app.shop.common.SearchText;
import app.shop.customer.CustomerService;
import app.shop.vehicle.Plate;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lastik oteli: emanet alma, rafta dururken düzeltme, teslim etme ve arama.
 *
 * <p>Emanet numarası dükkân içinde sıralıdır ve kayıtla aynı işlemde alınır. Etiketteki QR
 * tahmin edilemeyen bir kimlikle ({@code label_token}) kaydı açar.
 */
@Service
public class TireStorageService {

    /** Emanet numarası sayacının adı (bkz. V6 göçü, {@code app_next_counter}). */
    private static final String STORAGE_NO_COUNTER = "STORAGE_NO";

    /** Etiket kimliği: 128 bit rastgele, base64url (22 karakter). */
    private static final int TOKEN_BYTES = 16;

    private static final SecureRandom RANDOM = new SecureRandom();

    // Düz SQL değil JPQL: Hibernate üç tabloya da tenant_id koşulunu kendisi ekler.
    // Kullanılmayan ölçüt null verilir (LIKE NULL hiçbir satırla eşleşmez).
    private static final String SEARCH = """
            select t from TireStorage t
            where t.status = :status
              and (:all = true
                   or t.shelfCode like :shelf escape '\\'
                   or exists (select 1 from Vehicle v where v.id = t.vehicleId and v.plate like :plate escape '\\')
                   or exists (select 1 from Customer c where c.id = t.customerId and c.nameSearch like :name escape '\\'))
            order by %s
            """;

    private final TireStorageRepository storages;
    private final CustomerService customers;
    private final VehicleService vehicles;
    private final EntityManager entityManager;

    TireStorageService(TireStorageRepository storages, CustomerService customers, VehicleService vehicles,
            EntityManager entityManager) {
        this.storages = storages;
        this.customers = customers;
        this.vehicles = vehicles;
        this.entityManager = entityManager;
    }

    /**
     * Emanet alır. Aynı istek kimliğiyle ikinci kez çağrılırsa yeni kayıt yazılmaz, ilk kayıt döner.
     *
     * @param vehicleId müşterinin aracı (emanet araca göre tutulur, etikette plakası yazar)
     * @throws NotFoundException müşteri ya da araç yoksa ya da başka dükkâna aitse
     * @throws IllegalArgumentException araç bu müşterinin değilse
     */
    @Transactional
    public Created checkIn(long customerId, long vehicleId, StorageData data, UUID requestId, long actorId) {
        Optional<TireStorage> existing = requestId == null ? Optional.empty() : storages.findByRequestId(requestId);
        if (existing.isPresent()) {
            return new Created(existing.get().getId(), true);
        }
        customers.get(customerId);
        Vehicle vehicle = vehicles.get(vehicleId);
        if (vehicle.getCustomerId() != customerId) {
            throw new IllegalArgumentException("Araç bu müşteriye ait değil");
        }
        TireStorage storage = storages.save(new TireStorage(nextStorageNo(), customerId, vehicleId, data,
                newLabelToken(), requestId, actorId, Instant.now()));
        return new Created(storage.getId(), false);
    }

    /**
     * Rafta duran takımın bilgilerini düzeltir (raf değişikliği, yanlış giriş). Müşteri, araç,
     * numara ve etiket kimliği değişmez.
     *
     * @throws NotFoundException kayıt yoksa ya da başka dükkâna aitse
     * @throws IllegalStateException takım teslim edildiyse
     */
    @Transactional
    public void update(long id, StorageData data) {
        TireStorage storage = get(id);
        // Kilit: aynı anda gelen teslimle sıraya girer; teslim edilmişse değişiklik reddedilir.
        entityManager.refresh(storage, LockModeType.PESSIMISTIC_WRITE);
        storage.apply(data);
    }

    /**
     * Takımı müşteriye teslim eder; teslim kalıcıdır.
     *
     * @return teslim edildiyse {@code true}; zaten teslim edilmişse {@code false} (ikinci kez işlenmez)
     * @throws NotFoundException kayıt yoksa ya da başka dükkâna aitse
     */
    @Transactional
    public boolean checkOut(long id, long actorId) {
        TireStorage storage = get(id);
        // Kilit: aynı anda gelen iki teslimden ikincisi, ilki bitince kaydı teslim edilmiş görür.
        entityManager.refresh(storage, LockModeType.PESSIMISTIC_WRITE);
        if (storage.isReturned()) {
            return false;
        }
        storage.checkOut(actorId, Instant.now());
        return true;
    }

    /** @throws NotFoundException kayıt yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public TireStorage get(long id) {
        return storages.findById(id).orElseThrow(NotFoundException::new);
    }

    /** Etiketteki QR'ın açtığı kayıt; başka dükkânınki ya da olmayan kimlik boş döner. */
    @Transactional(readOnly = true)
    public Optional<TireStorage> findByLabelToken(String labelToken) {
        return labelToken == null ? Optional.empty() : storages.findByLabelToken(labelToken);
    }

    /** Aynı formdan daha önce açılmış emanet; yoksa boş. */
    @Transactional(readOnly = true)
    public Optional<Long> findByRequestId(UUID requestId) {
        return requestId == null ? Optional.empty() : storages.findByRequestId(requestId).map(TireStorage::getId);
    }

    /**
     * Rafta ya da teslim edilmiş takımlar; plaka, müşteri adı ya da raf koduyla arar.
     * Raftakiler en yeni giriş önce, teslim edilenler en yeni teslim önce sıralanır.
     *
     * @param query boşsa hepsi
     * @param limit en çok bu kadar kayıt
     */
    @Transactional(readOnly = true)
    public List<TireStorage> search(StorageStatus status, String query, int limit) {
        String text = query == null ? "" : query.strip();
        String order = status == StorageStatus.STORED ? "t.checkedInAt desc, t.id desc" : "t.checkedOutAt desc, t.id desc";
        return entityManager.createQuery(SEARCH.formatted(order), TireStorage.class)
                .setParameter("status", status)
                .setParameter("all", text.isEmpty())
                .setParameter("shelf", contains(ShelfCodes.searchFragment(text), 1))
                .setParameter("plate", contains(Plate.searchFragment(text), 2))
                .setParameter("name", contains(SearchText.fold(text), 2))
                .setMaxResults(limit)
                .getResultList();
    }

    /** Müşterinin rafta duran takımları, en yeni giriş önce. */
    @Transactional(readOnly = true)
    public List<TireStorage> storedForCustomer(long customerId) {
        return storages.findByCustomerIdAndStatusOrderByCheckedInAtDescIdDesc(customerId, StorageStatus.STORED);
    }

    /**
     * Verilen rafta duran takımlar (aynı rafa ikinci takım konmadan önce uyarmak için).
     *
     * @param shelfCode saklama biçiminde raf kodu
     */
    @Transactional(readOnly = true)
    public List<TireStorage> storedOnShelf(String shelfCode) {
        return storages.findByShelfCodeAndStatusOrderByIdDesc(shelfCode, StorageStatus.STORED);
    }

    /** Dükkânın sıradaki emanet numarası; kayıtla aynı işlemde alınır, sırada boşluk kalmaz. */
    private long nextStorageNo() {
        Object next = entityManager.createNativeQuery("select app_next_counter(:name)")
                .setParameter("name", STORAGE_NO_COUNTER)
                .getSingleResult();
        return ((Number) next).longValue();
    }

    private static String newLabelToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** {@code %parça%} kalıbı; parça çok kısaysa ölçüt kullanılmaz ({@code null}). */
    private static String contains(String fragment, int minLength) {
        return fragment.length() >= minLength ? "%" + SearchText.escapeLike(fragment) + "%" : null;
    }

    /** @param duplicate bu istek daha önce işlenmişti; yeni kayıt yazılmadı */
    public record Created(long storageId, boolean duplicate) {
    }

}
