package app.shop.support;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import app.shop.payment.PaymentMethod;
import app.shop.purchase.NewPurchase;
import app.shop.purchase.PayablesService;
import app.shop.purchase.PurchaseService;
import app.shop.purchase.SupplierData;
import app.shop.purchase.SupplierService;
import app.shop.support.Fixtures.Shop;
import app.shop.tenancy.TenantContext;

import org.springframework.stereotype.Component;

/** Testler için tedarikçi, alış ve tedarikçi ödemesi açar (dükkân sahibi adına). */
@Component
public class PurchaseFixtures {

    private final SupplierService suppliers;
    private final PurchaseService purchases;
    private final PayablesService payables;

    PurchaseFixtures(SupplierService suppliers, PurchaseService purchases, PayablesService payables) {
        this.suppliers = suppliers;
        this.purchases = purchases;
        this.payables = payables;
    }

    /** @param termDays varsayılan vade (gün) */
    public long createSupplier(Shop shop, String name, int termDays) {
        return TenantContext.callAsTenant(shop.tenantId(),
                () -> suppliers.create(new SupplierData(name, null, null, null, termDays, null)));
    }

    /**
     * Vadeli alış.
     *
     * @param dueDate vade ya da {@code null} (tedarikçinin vadesi)
     */
    public long purchaseOnTerm(Shop shop, long supplierId, LocalDate invoiceDate, LocalDate dueDate,
            NewPurchase.Line... lines) {
        return create(shop, new NewPurchase(supplierId, null, invoiceDate, dueDate, null, List.of(lines), null,
                UUID.randomUUID()));
    }

    /** Peşin alış (tutarın tamamı alışla birlikte ödenir). */
    public long purchasePaid(Shop shop, long supplierId, LocalDate invoiceDate, PaymentMethod method,
            NewPurchase.Line... lines) {
        return create(shop, new NewPurchase(supplierId, null, invoiceDate, null, method, List.of(lines), null,
                UUID.randomUUID()));
    }

    /** Tedarikçiye ödeme; ödemenin kimliği. */
    public long pay(Shop shop, long supplierId, String amount, PaymentMethod method) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> payables.pay(supplierId, method,
                new BigDecimal(amount), null, UUID.randomUUID(), shop.ownerId()).paymentId());
    }

    /** @param unitCost KDV dahil birim alış fiyatı (ör. "2500") */
    public static NewPurchase.Line item(long productId, int quantity, String unitCost) {
        return new NewPurchase.Line(productId, quantity, new BigDecimal(unitCost));
    }

    private long create(Shop shop, NewPurchase request) {
        return TenantContext.callAsTenant(shop.tenantId(),
                () -> purchases.create(request, shop.ownerId()).purchaseId());
    }

}
