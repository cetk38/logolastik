package app.shop.web.purchases;

import org.springframework.validation.Errors;

/** Alış ya da tedarikçi ödemesi iptali: neden zorunludur. */
public class CancelReasonForm {

    private String reason;

    void validate(Errors errors) {
        if (reason == null) {
            errors.rejectValue("reason", "required", "İptal nedeni boş olamaz; neden iptal ettiğinizi yazın");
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
