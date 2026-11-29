package app.shop.web.customers;

import java.util.Optional;

import app.shop.common.PhoneNumbers;
import app.shop.customer.Customer;
import app.shop.customer.CustomerData;
import app.shop.customer.CustomerType;
import app.shop.vehicle.Plate;
import app.shop.vehicle.VehicleData;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.validation.Errors;

/**
 * Müşteri formu. Yeni müşteri ekranında isteğe bağlı olarak ilk aracın bilgileri de
 * girilir ({@code plate}, {@code vehicleDescription}, {@code tireSize}); düzenleme
 * ekranında bu alanlar kullanılmaz.
 */
public class CustomerForm {

    @NotBlank(message = "Ad boş olamaz")
    @Size(max = 120, message = "Ad en fazla 120 karakter olabilir")
    private String fullName;

    private String phone;

    @NotNull(message = "Müşteri türünü seçin")
    private CustomerType type = CustomerType.INDIVIDUAL;

    private String taxNo;

    @Size(max = 1000, message = "Not en fazla 1000 karakter olabilir")
    private String note;

    private String plate;

    @Size(max = 200, message = "Araç açıklaması en fazla 200 karakter olabilir")
    private String vehicleDescription;

    @Size(max = 30, message = "Lastik ebadı en fazla 30 karakter olabilir")
    private String tireSize;

    public static CustomerForm from(Customer customer) {
        CustomerForm form = new CustomerForm();
        form.fullName = customer.getFullName();
        form.phone = customer.getPhone() == null ? null : PhoneNumbers.format(customer.getPhone());
        form.type = customer.getType();
        form.taxNo = customer.getTaxNo();
        form.note = customer.getNote();
        return form;
    }

    /** Bean Validation ile ifade edilemeyen denetimler: telefon, vergi no ve plaka biçimi. */
    public void validate(Errors errors) {
        if (phone != null && PhoneNumbers.normalize(phone).isEmpty()) {
            errors.rejectValue("phone", "invalid", "Telefonu alan koduyla yazın, ör. 0532 123 45 67");
        }
        if (type == CustomerType.COMMERCIAL && taxNo != null && !taxNoDigits().matches("[0-9]{10}|[0-9]{11}")) {
            errors.rejectValue("taxNo", "invalid", "Vergi no 10 ya da 11 rakam olmalı");
        }
        if (plate != null && Plate.normalize(plate).isEmpty()) {
            errors.rejectValue("plate", "invalid", VehicleForm.PLATE_FORMAT_MESSAGE);
        }
        if (plate == null && (vehicleDescription != null || tireSize != null)) {
            errors.rejectValue("plate", "required", "Araç bilgisi girdiniz; plakayı da yazın ya da araç alanlarını boşaltın");
        }
    }

    public CustomerData toCustomerData() {
        String normalizedPhone = phone == null ? null : PhoneNumbers.normalize(phone).orElseThrow();
        String normalizedTaxNo = taxNo == null ? null : taxNoDigits();
        return new CustomerData(fullName, normalizedPhone, type, normalizedTaxNo, note);
    }

    /** Plaka girildiyse ilk aracın bilgileri. */
    public Optional<VehicleData> toVehicleData() {
        if (plate == null) {
            return Optional.empty();
        }
        return Optional.of(new VehicleData(Plate.normalize(plate).orElseThrow(), vehicleDescription, tireSize, null));
    }

    private String taxNoDigits() {
        return taxNo.replaceAll("[\\s.-]", "");
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public CustomerType getType() {
        return type;
    }

    public void setType(CustomerType type) {
        this.type = type;
    }

    public String getTaxNo() {
        return taxNo;
    }

    public void setTaxNo(String taxNo) {
        this.taxNo = taxNo;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getPlate() {
        return plate;
    }

    public void setPlate(String plate) {
        this.plate = plate;
    }

    public String getVehicleDescription() {
        return vehicleDescription;
    }

    public void setVehicleDescription(String vehicleDescription) {
        this.vehicleDescription = vehicleDescription;
    }

    public String getTireSize() {
        return tireSize;
    }

    public void setTireSize(String tireSize) {
        this.tireSize = tireSize;
    }

}
