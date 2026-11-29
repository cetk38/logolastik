package app.shop.web.sales;

import org.springframework.validation.Errors;

/** Satış iptali: neden zorunludur. */
public class SaleCancelForm {

    private String reason;

    public void validate(Errors errors) {
        if (reason == null) {
            errors.rejectValue("reason", "required", "İptal nedeni boş olamaz; satışı neden iptal ettiğinizi yazın");
        } else if (reason.length() > 500) {
            errors.rejectValue("reason", "tooLong", "İptal nedeni en fazla 500 karakter olabilir");
        }
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

}
