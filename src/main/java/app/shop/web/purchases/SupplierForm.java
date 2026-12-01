package app.shop.web.purchases;

import java.util.Optional;

import app.shop.common.PhoneNumbers;
import app.shop.purchase.Supplier;
import app.shop.purchase.SupplierData;

import org.springframework.validation.Errors;

/** Yeni tedarikçi ve tedarikçi düzenleme. */
public class SupplierForm {

    /** Yeni tedarikçide önerilen vade (gün). */
    static final String DEFAULT_TERM = "90";

    private String name;
    private String phone;
    private String taxNo;
    private String taxOffice;
    private String paymentTermDays = DEFAULT_TERM;
    private String note;

    static SupplierForm of(Supplier supplier) {
        SupplierForm form = new SupplierForm();
        form.name = supplier.getName();
        form.phone = supplier.getPhone() == null ? null : PhoneNumbers.format(supplier.getPhone());
        form.taxNo = supplier.getTaxNo();
        form.taxOffice = supplier.getTaxOffice();
        form.paymentTermDays = Integer.toString(supplier.getPaymentTermDays());
        form.note = supplier.getNote();
        return form;
    }

    void validate(Errors errors) {
        if (name == null) {
            errors.rejectValue("name", "required", "Tedarikçinin adı boş olamaz");
        } else if (name.length() > 200) {
            errors.rejectValue("name", "tooLong", "Ad en fazla 200 karakter olabilir");
        }
        if (phone != null && PhoneNumbers.normalize(phone).isEmpty()) {
            errors.rejectValue("phone", "invalid", "Telefonu 10 ya da 11 hane yazın, ör. 0212 555 66 77");
        }
        if (taxNo != null && !taxNo.matches("[0-9]{10}|[0-9]{11}")) {
            errors.rejectValue("taxNo", "invalid", "Vergi no 10, TC kimlik no 11 hane olmalı (yalnızca rakam)");
        }
        if (taxOffice != null && taxOffice.length() > 100) {
            errors.rejectValue("taxOffice", "tooLong", "Vergi dairesi en fazla 100 karakter olabilir");
        }
        if (termValue().isEmpty()) {
            errors.rejectValue("paymentTermDays", "invalid", "Vade 0 ile 365 gün arasında bir sayı olmalı (peşin için 0)");
        }
        if (note != null && note.length() > 500) {
            errors.rejectValue("note", "tooLong", "Not en fazla 500 karakter olabilir");
        }
    }

    /** {@link #validate} hatasız geçtiyse kaydedilecek bilgiler. */
    SupplierData data() {
        return new SupplierData(name, phone == null ? null : PhoneNumbers.normalize(phone).orElseThrow(), taxNo,
                taxOffice, termValue().orElseThrow(), note);
    }

    private Optional<Integer> termValue() {
        if (paymentTermDays == null) {
            return Optional.of(0);
        }
        if (!paymentTermDays.matches("[0-9]{1,3}")) {
            return Optional.empty();
        }
        int days = Integer.parseInt(paymentTermDays);
        return days <= 365 ? Optional.of(days) : Optional.empty();
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getTaxNo() {
        return taxNo;
    }

    public void setTaxNo(String taxNo) {
        this.taxNo = taxNo;
    }

    public String getTaxOffice() {
        return taxOffice;
    }

    public void setTaxOffice(String taxOffice) {
        this.taxOffice = taxOffice;
    }

    public String getPaymentTermDays() {
        return paymentTermDays;
    }

    public void setPaymentTermDays(String paymentTermDays) {
        this.paymentTermDays = paymentTermDays;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

}
