package app.shop.web.tirehotel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import app.shop.tire.Season;
import app.shop.tire.TireSize;
import app.shop.tirehotel.ShelfCodes;
import app.shop.tirehotel.StorageData;
import app.shop.tirehotel.TireStorage;
import app.shop.web.RequestIds;
import app.shop.web.customers.CustomerChoice;

import org.springframework.validation.Errors;

/**
 * Emanet formu: yeni emanette müşteri ve araçla birlikte, düzenlemede yalnızca emanetin
 * bilgileri. Sayı alanları metin olarak alınır ki hata iletileri Türkçe ve anlaşılır olsun.
 */
public class StorageForm implements CustomerChoice {

    static final int MAX_QUANTITY = 10;
    private static final BigDecimal MAX_TREAD = new BigDecimal("30");
    private static final Pattern TREAD = Pattern.compile("[0-9]{1,2}([.,][0-9])?");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    /** Tekrar koruması için formun istek kimliği. */
    private String requestId;

    // --- Müşteri ve araç (yalnızca yeni emanette) ---
    private Long customerId;
    private Long vehicleId;
    private String customerQuery;
    private boolean newCustomer;
    private String newCustomerName;
    private String newCustomerPhone;
    private String newPlate;

    // --- Emanetin bilgileri ---
    private String shelfCode;
    private String tireSize;
    private String brand;
    private String season;
    private String quantity = "4";
    private boolean withRims;
    private String treadDepth;
    private String note;

    /** Düzenleme formu: kaydın şu anki bilgileriyle dolu. */
    static StorageForm from(TireStorage storage) {
        StorageForm form = new StorageForm();
        form.shelfCode = storage.getShelfCode();
        form.tireSize = storage.getTireSize();
        form.brand = storage.getBrand();
        form.season = storage.getSeason().name();
        form.quantity = Integer.toString(storage.getQuantity());
        form.withRims = storage.isWithRims();
        form.treadDepth = storage.getTreadDepthMm() == null ? null
                : storage.getTreadDepthMm().stripTrailingZeros().toPlainString().replace('.', ',');
        form.note = storage.getNote();
        return form;
    }

    /** Emanetin bilgilerini denetler (müşteri ve araç ayrıca denetlenir). */
    public void validateDetails(Errors errors) {
        if (shelfCode == null) {
            errors.rejectValue("shelfCode", "required", "Raf kodu boş olamaz");
        } else if (ShelfCodes.normalize(shelfCode).isEmpty()) {
            errors.rejectValue("shelfCode", "invalid",
                    "Raf kodu en çok 20 karakter olabilir; harf, rakam, boşluk ve - / . kullanın, ör. A-12");
        }
        if (tireSize == null) {
            errors.rejectValue("tireSize", "required", "Ebat boş olamaz");
        } else if (tireSizeValue().length() > 30) {
            errors.rejectValue("tireSize", "tooLong", "Ebat en çok 30 karakter olabilir");
        }
        if (brand != null && brand.length() > 60) {
            errors.rejectValue("brand", "tooLong", "Marka en çok 60 karakter olabilir");
        }
        if (seasonValue().isEmpty()) {
            errors.rejectValue("season", "required", "Mevsimi seçin: Yaz, Kış ya da 4 Mevsim");
        }
        if (quantityValue().isEmpty()) {
            errors.rejectValue("quantity", "invalid", "Adet 1 ile " + MAX_QUANTITY + " arasında bir sayı olmalı");
        }
        if (treadDepth != null && treadDepthValue().isEmpty()) {
            errors.rejectValue("treadDepth", "invalid", "Diş derinliğini milimetre olarak yazın, ör. 6,5");
        }
        if (note != null && note.length() > 500) {
            errors.rejectValue("note", "tooLong", "Not en fazla 500 karakter olabilir");
        }
    }

    /** {@link #validateDetails} hatasız geçtiyse emanetin bilgileri. */
    public StorageData toData() {
        return new StorageData(ShelfCodes.normalize(shelfCode).orElseThrow(), tireSizeValue(), brand,
                seasonValue().orElseThrow(), quantityValue().orElseThrow(), withRims,
                treadDepth == null ? null : treadDepthValue().orElseThrow(), note);
    }

    /** Tanınan ebat "205/55 R16" biçimine getirilir; tanınmayan yazıldığı gibi kalır. */
    String tireSizeValue() {
        if (tireSize == null) {
            return "";
        }
        return TireSize.parse(tireSize).map(TireSize::format)
                .orElseGet(() -> SPACES.matcher(tireSize.strip()).replaceAll(" "));
    }

    Optional<Season> seasonValue() {
        try {
            return season == null ? Optional.empty() : Optional.of(Season.valueOf(season));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    Optional<Integer> quantityValue() {
        if (quantity == null || !quantity.matches("[0-9]{1,2}")) {
            return Optional.empty();
        }
        int value = Integer.parseInt(quantity);
        return value >= 1 && value <= MAX_QUANTITY ? Optional.of(value) : Optional.empty();
    }

    Optional<BigDecimal> treadDepthValue() {
        if (treadDepth == null || !TREAD.matcher(treadDepth).matches()) {
            return Optional.empty();
        }
        BigDecimal value = new BigDecimal(treadDepth.replace(',', '.')).setScale(1, RoundingMode.UNNECESSARY);
        return value.compareTo(MAX_TREAD) <= 0 ? Optional.of(value) : Optional.empty();
    }

    /** Formun istek kimliği; yoksa ya da bozuksa yenisi üretilir. */
    public UUID requestIdValue() {
        return RequestIds.parse(requestId);
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    @Override
    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public Long getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(Long vehicleId) {
        this.vehicleId = vehicleId;
    }

    public String getCustomerQuery() {
        return customerQuery;
    }

    public void setCustomerQuery(String customerQuery) {
        this.customerQuery = customerQuery;
    }

    public boolean isNewCustomer() {
        return newCustomer;
    }

    public void setNewCustomer(boolean newCustomer) {
        this.newCustomer = newCustomer;
    }

    public String getNewCustomerName() {
        return newCustomerName;
    }

    public void setNewCustomerName(String newCustomerName) {
        this.newCustomerName = newCustomerName;
    }

    public String getNewCustomerPhone() {
        return newCustomerPhone;
    }

    public void setNewCustomerPhone(String newCustomerPhone) {
        this.newCustomerPhone = newCustomerPhone;
    }

    public String getNewPlate() {
        return newPlate;
    }

    public void setNewPlate(String newPlate) {
        this.newPlate = newPlate;
    }

    public String getShelfCode() {
        return shelfCode;
    }

    public void setShelfCode(String shelfCode) {
        this.shelfCode = shelfCode;
    }

    public String getTireSize() {
        return tireSize;
    }

    public void setTireSize(String tireSize) {
        this.tireSize = tireSize;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public String getSeason() {
        return season;
    }

    public void setSeason(String season) {
        this.season = season;
    }

    public String getQuantity() {
        return quantity;
    }

    public void setQuantity(String quantity) {
        this.quantity = quantity;
    }

    public boolean isWithRims() {
        return withRims;
    }

    public void setWithRims(boolean withRims) {
        this.withRims = withRims;
    }

    public String getTreadDepth() {
        return treadDepth;
    }

    public void setTreadDepth(String treadDepth) {
        this.treadDepth = treadDepth;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

}
