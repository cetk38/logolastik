package app.shop.web.sales;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import app.shop.customer.CustomerData;
import app.shop.sale.NewSale;
import app.shop.sale.SalePayment;
import app.shop.sale.SaleService;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleService;
import app.shop.web.customers.CustomerDirectory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Yeni satış ekranının kaydı: gerekiyorsa yeni müşteriyi ve aracını açar, sonra satışı
 * yazar. Hepsi tek işlemdir; satış yazılamazsa müşteri de açılmaz.
 *
 * <p>Satış çekirdeği ({@code app.shop.sale}) aracı bilmez; müşteri, araç ve satışı burası
 * birleştirir.
 */
@Service
public class SaleCheckout {

    private final SaleService sales;
    private final CustomerDirectory directory;
    private final VehicleService vehicles;

    SaleCheckout(SaleService sales, CustomerDirectory directory, VehicleService vehicles) {
        this.sales = sales;
        this.directory = directory;
        this.vehicles = vehicles;
    }

    /**
     * @throws app.shop.common.NotFoundException müşteri, araç ya da ürünlerden biri yoksa ya da
     *         başka dükkâna aitse
     * @throws app.shop.vehicle.PlateAlreadyRegisteredException yeni müşterinin plakası kayıtlıysa
     */
    @Transactional
    public SaleService.Created register(Checkout checkout, long actorId) {
        // Tekrar gelen istekte yeni müşteri de ikinci kez açılmasın: önce satışa bakılır.
        Optional<Long> existing = sales.findByRequestId(checkout.requestId());
        if (existing.isPresent()) {
            return new SaleService.Created(existing.get(), true);
        }

        Long customerId = checkout.customerId();
        Long vehicleId = checkout.vehicleId();
        if (checkout.newCustomer() != null) {
            NewCustomer newCustomer = checkout.newCustomer();
            customerId = directory.register(newCustomer.customer(), newCustomer.vehicle());
            vehicleId = newCustomer.vehicle() == null ? null
                    : vehicles.findByPlate(newCustomer.vehicle().plate()).map(Vehicle::getId).orElseThrow();
        } else if (vehicleId != null) {
            // Araç seçiliyse müşteri aracın sahibidir; formdan gelen müşteri kimliğine bakılmaz.
            customerId = vehicles.get(vehicleId).getCustomerId();
        }

        return sales.create(new NewSale(customerId, vehicleId, checkout.lines(), checkout.payment(),
                checkout.note(), checkout.requestId()), actorId);
    }

    /**
     * @param customerId seçili müşteri ya da {@code null}
     * @param vehicleId seçili araç ya da {@code null}
     * @param newCustomer satışla birlikte açılacak müşteri ya da {@code null}
     */
    public record Checkout(Long customerId, Long vehicleId, NewCustomer newCustomer, List<NewSale.Line> lines,
            SalePayment payment, String note, UUID requestId) {
    }

    /** @param vehicle yeni müşterinin aracı; plaka girilmediyse {@code null} */
    public record NewCustomer(CustomerData customer, VehicleData vehicle) {
    }

}
