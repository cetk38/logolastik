package app.shop.web.stock;

import org.springframework.validation.Errors;

/** Düzeltme: rafta sayılan adet ve düzeltmenin nedeni. */
public class StockAdjustmentForm {

    private String countedQuantity;
    private String reason;

    public void validate(Errors errors) {
        if (countedQuantity == null) {
            errors.rejectValue("countedQuantity", "required", "Sayılan adet boş olamaz");
        } else if (ProductForm.wholeNumber(countedQuantity).isEmpty()) {
            errors.rejectValue("countedQuantity", "invalid", "Sayılan adet 0 ile 100.000 arasında bir sayı olmalı");
        }
        if (reason == null) {
            errors.rejectValue("reason", "required", "Neden boş olamaz; düzeltmeyi neden yaptığınızı yazın");
        } else if (reason.length() > 500) {
            errors.rejectValue("reason", "tooLong", "Neden en fazla 500 karakter olabilir");
        }
    }

    public int countedQuantityValue() {
        return ProductForm.wholeNumber(countedQuantity).orElseThrow();
    }

    public String getCountedQuantity() {
        return countedQuantity;
    }

    public void setCountedQuantity(String countedQuantity) {
        this.countedQuantity = countedQuantity;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

}
