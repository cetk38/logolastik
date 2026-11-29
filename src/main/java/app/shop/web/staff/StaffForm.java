package app.shop.web.staff;

import app.shop.common.PhoneNumbers;

import org.springframework.validation.Errors;

/** Çalışan ekleme: ad ve giriş telefonu (cep). Parolayı sistem üretir. */
public class StaffForm {

    private String fullName;
    private String phone;

    public void validate(Errors errors) {
        if (fullName == null) {
            errors.rejectValue("fullName", "required", "Ad soyad boş olamaz");
        } else if (fullName.length() > 120) {
            errors.rejectValue("fullName", "tooLong", "Ad soyad en fazla 120 karakter olabilir");
        }
        if (phone == null) {
            errors.rejectValue("phone", "required", "Cep telefonu boş olamaz; çalışan bu numarayla giriş yapar");
        } else if (PhoneNumbers.normalizeMobile(phone).isEmpty()) {
            errors.rejectValue("phone", "invalid", "Cep telefonunu 05xx xxx xx xx biçiminde yazın");
        }
    }

    /** {@link #validate} hatasız geçtiyse saklama biçiminde telefon. */
    String phoneValue() {
        return PhoneNumbers.normalizeMobile(phone).orElseThrow();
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

}
