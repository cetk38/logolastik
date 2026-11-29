package app.shop.web.sales;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import app.shop.common.Money;
import app.shop.customer.Customer;
import app.shop.customer.CustomerService;
import app.shop.product.Product;
import app.shop.product.ProductService;
import app.shop.sale.SaleCalculator;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleService;

import org.springframework.stereotype.Component;

/**
 * Yeni satış formunun ekranda gösterilecek hâlini hesaplar: seçili müşteri, satırların
 * adları ve tutarları, stok uyarıları, toplamlar. Veritabanına yazmaz.
 */
@Component
public class SaleDrafts {

    private final CustomerService customers;
    private final VehicleService vehicles;
    private final ProductService products;

    SaleDrafts(CustomerService customers, VehicleService vehicles, ProductService products) {
        this.customers = customers;
        this.vehicles = vehicles;
        this.products = products;
    }

    /**
     * @throws app.shop.common.NotFoundException formdaki müşteri, araç ya da ürün yoksa ya da
     *         başka dükkâna aitse
     */
    Draft view(NewSaleForm form) {
        List<LineView> lines = new ArrayList<>();
        List<SaleCalculator.Line> calculatorLines = new ArrayList<>();
        boolean allValid = true;
        for (NewSaleForm.Line line : form.getLines()) {
            Product product = products.get(line.getProductId());
            Optional<Integer> quantity = line.quantityValue();
            Optional<BigDecimal> unitPrice = Money.parse(line.getUnitPrice());
            BigDecimal lineTotal = null;
            if (quantity.isPresent() && unitPrice.isPresent()) {
                try {
                    lineTotal = SaleCalculator.line(quantity.get(), unitPrice.get(), product.getVatRate()).totalGross();
                    calculatorLines.add(new SaleCalculator.Line(quantity.get(), unitPrice.get(), product.getVatRate()));
                } catch (IllegalArgumentException tooLarge) {
                    allValid = false;
                }
            } else {
                allValid = false;
            }
            boolean insufficient = product.tracksStock() && quantity.isPresent()
                    && quantity.get() > product.getQuantity();
            lines.add(new LineView(product.getId(), product.getName(), product.isActive(), product.tracksStock(),
                    product.getQuantity(), insufficient, lineTotal));
        }

        SaleCalculator.Totals totals = null;
        if (allValid) {
            try {
                totals = SaleCalculator.totals(calculatorLines);
            } catch (IllegalArgumentException tooLarge) {
                totals = null;
            }
        }
        return new Draft(customer(form), lines, totals);
    }

    /** Seçili müşteri ve araç; araç seçiliyse müşteri aracın sahibidir. */
    private CustomerSummary customer(NewSaleForm form) {
        if (form.getVehicleId() != null) {
            Vehicle vehicle = vehicles.get(form.getVehicleId());
            Customer owner = customers.get(vehicle.getCustomerId());
            return new CustomerSummary(owner.getId(), owner.getFullName(), owner.getPhone(), vehicle.getId(),
                    vehicle.getPlate());
        }
        if (form.getCustomerId() != null) {
            Customer customer = customers.get(form.getCustomerId());
            return new CustomerSummary(customer.getId(), customer.getFullName(), customer.getPhone(), null, null);
        }
        return null;
    }

    /**
     * @param customer seçili müşteri; yoksa {@code null}
     * @param lines formdaki satırlarla aynı sırada
     * @param totals toplamlar; satırlardan biri geçersizse {@code null}
     */
    public record Draft(CustomerSummary customer, List<LineView> lines, SaleCalculator.Totals totals) {
    }

    /** @param plate saklama biçiminde plaka; araç seçilmediyse {@code null} */
    public record CustomerSummary(long id, String name, String phone, Long vehicleId, String plate) {
    }

    /**
     * @param active ürün satışta mı; pasif ürün sepette kalmışsa kayıt reddedilir
     * @param stock ürünün şu anki stok adedi (hizmette anlamsız)
     * @param insufficient satılan adet stoktan fazla; satış engellenmez, uyarı gösterilir
     * @param lineTotal satır tutarı; adet ya da fiyat geçersizse {@code null}
     */
    public record LineView(long productId, String name, boolean active, boolean tracksStock, int stock,
            boolean insufficient, BigDecimal lineTotal) {
    }

}
