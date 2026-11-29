package app.shop.web.debts;

import org.springframework.validation.Errors;

/** Tahsilat iptali: neden zorunludur. */
public class CollectionCancelForm {

    private String reason;

    public void validate(Errors errors) {
        if (reason == null) {
            errors.rejectValue("reason", "required",
                    "İptal nedeni boş olamaz; tahsilatı neden iptal ettiğinizi yazın");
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
