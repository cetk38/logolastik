package app.shop.web.stock;

import java.math.BigDecimal;
import java.util.UUID;

import app.shop.common.Money;
import app.shop.web.RequestIds;

import org.springframework.validation.Errors;

/** Stok girişi: gelen malın adedi ve (yalnızca dükkân sahibi için) birim alış fiyatı. */
public class StockEntryForm {

    private String quantity;
    private String unitCost;
    private String note;

    /** Tekrar koruması için formun istek kimliği. */
    private String requestId;

    /** @param costAllowed alış fiyatı bu kullanıcıdan kabul ediliyor mu (yalnızca dükkân sahibi) */
    public void validate(Errors errors, boolean costAllowed) {
        if (quantity == null) {
            errors.rejectValue("quantity", "required", "Adet boş olamaz");
        } else if (quantityValue() < 1) {
            errors.rejectValue("quantity", "invalid", "Adet 1 ile 100.000 arasında bir sayı olmalı");
        }
        if (costAllowed && unitCost != null && Money.parse(unitCost).isEmpty()) {
            errors.rejectValue("unitCost", "invalid", "Alış fiyatını rakamla yazın, ör. 2.800 ya da 2.800,50");
        }
        if (note != null && note.length() > 500) {
            errors.rejectValue("note", "tooLong", "Not en fazla 500 karakter olabilir");
        }
    }

    /** Geçerli adet; geçersizse 0. */
    public int quantityValue() {
        return ProductForm.wholeNumber(quantity).orElse(0);
    }

    /** @return birim alış fiyatı; girilmediyse ya da kullanıcıdan kabul edilmiyorsa {@code null} */
    public BigDecimal unitCostValue(boolean costAllowed) {
        return costAllowed && unitCost != null ? Money.parse(unitCost).orElseThrow() : null;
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

    public String getQuantity() {
        return quantity;
    }

    public void setQuantity(String quantity) {
        this.quantity = quantity;
    }

    public String getUnitCost() {
        return unitCost;
    }

    public void setUnitCost(String unitCost) {
        this.unitCost = unitCost;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

}
