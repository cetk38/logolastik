package app.shop.web.platform;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Optional;

import app.shop.common.PhoneNumbers;

import org.springframework.validation.Errors;

/** Yeni dükkân ve sahibi; tek formda açılır. */
public class ShopForm {

    private String name;
    private String city;
    private String phone;
    /** {@code 2027-11-29} biçiminde (tarih alanı). */
    private String subscriptionEndsOn;
    private String ownerName;
    private String ownerPhone;

    public void validate(Errors errors) {
        if (name == null) {
            errors.rejectValue("name", "required", "Dükkân adı boş olamaz");
        } else if (name.length() > 120) {
            errors.rejectValue("name", "tooLong", "Dükkân adı en fazla 120 karakter olabilir");
        }
        if (city != null && city.length() > 60) {
            errors.rejectValue("city", "tooLong", "Şehir en fazla 60 karakter olabilir");
        }
        if (phone != null && PhoneNumbers.normalize(phone).isEmpty()) {
            errors.rejectValue("phone", "invalid", "Telefonu alan koduyla yazın, ör. 0212 555 66 77");
        }
        if (date(subscriptionEndsOn).isEmpty()) {
            errors.rejectValue("subscriptionEndsOn", "invalid", "Abonelik bitiş tarihini seçin");
        }
        if (ownerName == null) {
            errors.rejectValue("ownerName", "required", "Sahibin adı boş olamaz");
        } else if (ownerName.length() > 120) {
            errors.rejectValue("ownerName", "tooLong", "Ad en fazla 120 karakter olabilir");
        }
        if (ownerPhone == null) {
            errors.rejectValue("ownerPhone", "required", "Sahibin cep telefonu boş olamaz; bu numarayla giriş yapar");
        } else if (PhoneNumbers.normalizeMobile(ownerPhone).isEmpty()) {
            errors.rejectValue("ownerPhone", "invalid", "Cep telefonunu 05xx xxx xx xx biçiminde yazın");
        }
    }

    /** Tarih alanının değeri; boşsa ya da bozuksa boş. 2000 öncesi ve 2100 sonrası kabul edilmez. */
    static Optional<LocalDate> date(String text) {
        if (text == null) {
            return Optional.empty();
        }
        try {
            LocalDate date = LocalDate.parse(text);
            return date.getYear() < 2000 || date.getYear() > 2100 ? Optional.empty() : Optional.of(date);
        } catch (DateTimeParseException ex) {
            return Optional.empty();
        }
    }

    LocalDate subscriptionEndsOnValue() {
        return date(subscriptionEndsOn).orElseThrow();
    }

    String phoneValue() {
        return phone == null ? null : PhoneNumbers.normalize(phone).orElseThrow();
    }

    String ownerPhoneValue() {
        return PhoneNumbers.normalizeMobile(ownerPhone).orElseThrow();
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getSubscriptionEndsOn() {
        return subscriptionEndsOn;
    }

    public void setSubscriptionEndsOn(String subscriptionEndsOn) {
        this.subscriptionEndsOn = subscriptionEndsOn;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }

    public String getOwnerPhone() {
        return ownerPhone;
    }

    public void setOwnerPhone(String ownerPhone) {
        this.ownerPhone = ownerPhone;
    }

}
