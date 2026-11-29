package app.shop.web.sales;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import app.shop.customer.Customer;
import app.shop.customer.CustomerRepository;
import app.shop.payment.Payment;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentService;
import app.shop.sale.Sale;
import app.shop.sale.SaleItem;
import app.shop.sale.SaleService;
import app.shop.tenant.TenantService;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Satışın fişte ve listede gösterilen hâlini hazırlar: müşteri, plaka, ödeme özeti, adlar. */
@Service
public class SaleViews {

    private final SaleService sales;
    private final PaymentService payments;
    private final CustomerRepository customers;
    private final VehicleRepository vehicles;
    private final AppUserRepository users;
    private final TenantService tenants;

    SaleViews(SaleService sales, PaymentService payments, CustomerRepository customers, VehicleRepository vehicles,
            AppUserRepository users, TenantService tenants) {
        this.sales = sales;
        this.payments = payments;
        this.customers = customers;
        this.vehicles = vehicles;
        this.users = users;
        this.tenants = tenants;
    }

    /**
     * Satışın fişi.
     *
     * @throws app.shop.common.NotFoundException satış yoksa ya da başka dükkâna aitse
     */
    @Transactional(readOnly = true)
    public Detail detail(long saleId) {
        Sale sale = sales.get(saleId);
        List<SaleItem> items = sales.items(saleId);
        PaymentSummary payment = PaymentSummary.of(sale.getTotalGross(), payments.forSale(saleId));
        Customer customer = sale.getCustomerId() == null ? null : customers.findById(sale.getCustomerId()).orElse(null);
        Vehicle vehicle = sale.getVehicleId() == null ? null : vehicles.findById(sale.getVehicleId()).orElse(null);
        Map<Long, String> userNames = userNames(Stream.of(sale.getCreatedBy(), sale.getCancelledBy()));

        String customerName = customer == null ? null : customer.getFullName();
        String plate = vehicle == null ? null : vehicle.getPlate();
        List<ReceiptText.Line> receiptLines = items.stream()
                .map(item -> new ReceiptText.Line(item.getDescription(), item.getQuantity(), item.getLineTotalGross()))
                .toList();
        ReceiptText.Receipt receipt = new ReceiptText.Receipt(
                tenants.findCurrentShop().map(shop -> shop.name()).orElse(""), sale.getSaleNo(), sale.getCreatedAt(),
                customerName, plate, receiptLines, sale.getTotalGross(), sale.getTotalVat(), payment.label(),
                payment.paid(), sale.isCancelled());

        return new Detail(sale.getId(), sale.getSaleNo(), sale.getCreatedAt(), sale.isCancelled(),
                sale.getCustomerId(), customerName, customer == null ? null : customer.getPhone(), plate,
                items.stream().map(item -> new Line(item.getDescription(), item.getQuantity(),
                        item.getUnitPriceGross(), item.getLineTotalGross())).toList(),
                sale.getTotalGross(), sale.getTotalVat(), payment, sale.getNote(),
                userNames.get(sale.getCreatedBy()), sale.getCancelledAt(), userNames.get(sale.getCancelledBy()),
                sale.getCancelReason(),
                ReceiptText.whatsappUrl(receipt, customer == null ? null : customer.getPhone()));
    }

    /** Verilen aralıkta ({@code from} dahil, {@code to} hariç) kaydedilen satışlar; en yenisi üstte. */
    @Transactional(readOnly = true)
    public List<Row> between(Instant from, Instant to) {
        List<Sale> found = sales.createdBetween(from, to);
        Map<Long, List<Payment>> paymentsBySale = payments.forSales(found.stream().map(Sale::getId).toList());
        Map<Long, Customer> customersById = customers
                .findAllById(found.stream().map(Sale::getCustomerId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Customer::getId, Function.identity()));
        Map<Long, Vehicle> vehiclesById = vehicles
                .findAllById(found.stream().map(Sale::getVehicleId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Vehicle::getId, Function.identity()));

        return found.stream()
                .map(sale -> {
                    Customer customer = customersById.get(sale.getCustomerId());
                    Vehicle vehicle = vehiclesById.get(sale.getVehicleId());
                    return new Row(sale.getId(), sale.getSaleNo(), sale.getCreatedAt(), sale.isCancelled(),
                            customer == null ? null : customer.getFullName(),
                            vehicle == null ? null : vehicle.getPlate(), sale.getTotalGross(),
                            PaymentSummary.of(sale.getTotalGross(), paymentsBySale.getOrDefault(sale.getId(), List.of())));
                })
                .toList();
    }

    private Map<Long, String> userNames(Stream<Long> ids) {
        return users.findAllById(ids.filter(Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
    }

    /**
     * Satışın ödeme özeti. Satış anında alınan tahsilatlardan hesaplanır; satış iptal
     * edildiğinde bu tahsilatlar da iptal edilir ama özet satışın nasıl ödendiğini gösterir.
     *
     * @param label "Nakit", "Kart", "Havale", "Veresiye" ya da "Ücretsiz"
     * @param paid satış anında alınan tutar
     * @param remaining satış anında sonraya kalan tutar; veresiye değilse 0
     */
    public record PaymentSummary(String label, BigDecimal paid, BigDecimal remaining) {

        static PaymentSummary of(BigDecimal total, List<Payment> linked) {
            BigDecimal paid = linked.stream().map(Payment::getAmount).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
            BigDecimal remaining = total.subtract(paid);
            String label;
            if (remaining.signum() > 0) {
                label = "Veresiye";
            } else if (linked.isEmpty()) {
                label = "Ücretsiz";
            } else {
                label = linked.stream().map(Payment::getMethod).distinct().map(PaymentMethod::label)
                        .collect(Collectors.joining(" + "));
            }
            return new PaymentSummary(label, paid, remaining);
        }

        /** Veresiye mi (sonraya kalan tutar var mı)? */
        public boolean credit() {
            return remaining.signum() > 0;
        }

    }

    /** Fişteki bir satır. */
    public record Line(String description, int quantity, BigDecimal unitPriceGross, BigDecimal lineTotalGross) {
    }

    /**
     * Satışın fiş sayfasındaki hâli.
     *
     * @param plate saklama biçiminde plaka; araç yoksa {@code null}
     * @param whatsappUrl fişi WhatsApp'ta paylaşma bağlantısı
     */
    public record Detail(long id, long saleNo, Instant createdAt, boolean cancelled, Long customerId,
            String customerName, String customerPhone, String plate, List<Line> lines, BigDecimal totalGross,
            BigDecimal totalVat, PaymentSummary payment, String note, String createdByName, Instant cancelledAt,
            String cancelledByName, String cancelReason, String whatsappUrl) {
    }

    /** Satış listesindeki bir satır. */
    public record Row(long id, long saleNo, Instant createdAt, boolean cancelled, String customerName, String plate,
            BigDecimal totalGross, PaymentSummary payment) {
    }

}
