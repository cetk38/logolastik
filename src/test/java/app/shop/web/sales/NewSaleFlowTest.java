package app.shop.web.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.shop.customer.Customer;
import app.shop.customer.CustomerRepository;
import app.shop.customer.CustomerService;
import app.shop.payment.Payment;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentRepository;
import app.shop.product.ProductData;
import app.shop.product.ProductKind;
import app.shop.product.ProductService;
import app.shop.product.StockMovement;
import app.shop.product.StockMovementType;
import app.shop.product.StockService;
import app.shop.sale.Sale;
import app.shop.sale.SaleItem;
import app.shop.sale.SaleRepository;
import app.shop.sale.SaleService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.HtmlForm;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Yeni satış ekranı, tarayıcının yaptığı gibi sınanır: sayfa açılır, formdaki alanlar okunur,
 * düğmeye basılır, dönen formla devam edilir ({@link HtmlForm}). Böylece şablonun ürettiği
 * alanların sunucuya geri bağlandığı da sınanmış olur.
 */
class NewSaleFlowTest extends IntegrationTest {

    private static final String FORM = "satis-formu";

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    SaleService sales;

    @Autowired
    SaleRepository saleRepository;

    @Autowired
    PaymentRepository paymentRepository;

    @Autowired
    ProductService products;

    @Autowired
    StockService stock;

    @Autowired
    CustomerService customers;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    VehicleService vehicles;

    Shop shop;
    MockHttpSession staff;
    /** Lastik: stokta 10 adet, 3.250,00 TL. */
    long tire;
    /** Hizmet: 150,00 TL. */
    long service;
    /** Hasan Öztürk, 0532 111 22 33, aracı 34 ABC 123. */
    long customerId;
    long vehicleId;

    /** Son açılan ya da dönen sayfanın HTML'i. */
    String html;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        staff = logins.asStaff(shop);
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        service = fixtures.createService(shop, "Balans ayarı", "150");
        customerId = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        vehicleId = fixtures.createVehicle(shop, customerId, "34 abc 123");
    }

    // --- Uçtan uca: arama, sepet, kayıt ---

    @Test
    void cashSale_fromSearchToSavedSale() throws Exception {
        HtmlForm form = open();
        assertThat(form.get("requestId")).matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        assertThat(form.get("payment")).as("varsayılan ödeme").isEqualTo("CASH");
        assertThat(html).contains("Henüz ürün eklenmedi");

        form = addProduct(form, "2055516", tire);
        assertThat(form.get("lines[0].productId")).isEqualTo(Long.toString(tire));
        assertThat(form.get("lines[0].quantity")).isEqualTo("1");
        assertThat(form.get("lines[0].unitPrice")).as("fiyat ürün kartından gelir").isEqualTo("3.250,00");
        assertThat(form.get("productQuery")).as("arama kutusu temizlenir").isEmpty();
        assertThat(html).contains("Lassa Snoways 4 205/55 R16 91H").contains("3.250,00 TL");

        form = press(form, "inc:0");
        assertThat(form.get("lines[0].quantity")).isEqualTo("2");
        form = addProduct(form, "balans", service);
        assertThat(form.get("lines[1].productId")).isEqualTo(Long.toString(service));
        assertThat(html).contains("6.500,00 TL").contains("150,00 TL").contains("6.650,00 TL");

        long saleId = saved(form);

        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getSaleNo()).isEqualTo(1);
        assertThat(sale.getTotalGross()).isEqualByComparingTo("6650.00");
        assertThat(sale.getTotalVat()).isEqualByComparingTo("1108.33");
        assertThat(sale.getCustomerId()).isNull();
        assertThat(sale.getCreatedBy()).isEqualTo(shop.staffId());
        List<SaleItem> items = inShop(() -> sales.items(saleId));
        assertThat(items).extracting(SaleItem::getProductId).containsExactly(tire, service);
        assertThat(items).extracting(SaleItem::getQuantity).containsExactly(2, 1);
        List<Payment> payments = paymentsOf(saleId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getMethod()).isEqualTo(PaymentMethod.CASH);
        assertThat(payments.get(0).getAmount()).isEqualByComparingTo("6650.00");
        assertThat(quantityOf(tire)).isEqualTo(8);
        StockMovement movement = inShop(() -> stock.history(tire, 1)).get(0);
        assertThat(movement.getType()).isEqualTo(StockMovementType.SALE);
        assertThat(movement.getQuantity()).isEqualTo(-2);
        assertThat(movement.getSaleId()).isEqualTo(saleId);
    }

    @ParameterizedTest
    @EnumSource(PaymentMethod.class)
    void paymentButtons_recordTheChosenMethod(PaymentMethod method) throws Exception {
        HtmlForm form = addProduct(open(), "balans", service).set("payment", method.name());

        long saleId = saved(form);

        assertThat(paymentsOf(saleId)).extracting(Payment::getMethod).containsExactly(method);
        assertThat(paymentsOf(saleId).get(0).getAmount()).isEqualByComparingTo("150.00");
    }

    @Test
    void ownerCanSellToo() throws Exception {
        staff = logins.asOwner(shop);

        long saleId = saved(addProduct(open(), "balans", service));

        assertThat(inShop(() -> sales.get(saleId)).getCreatedBy()).isEqualTo(shop.ownerId());
    }

    // --- Sepet işlemleri ---

    @Test
    void cartButtons_changeTheFormOnly_andNothingIsWrittenUntilSave() throws Exception {
        HtmlForm form = addProduct(open(), "2055516", tire);

        // Aynı ürün ikinci kez eklenince yeni satır açılmaz, adet artar.
        form = addProduct(form, "lassa", tire);
        assertThat(form.get("lines[0].quantity")).isEqualTo("2");
        assertThat(form.has("lines[1].productId")).isFalse();

        // Eksi 1'in altına inmez.
        form = press(press(form, "dec:0"), "dec:0");
        assertThat(form.get("lines[0].quantity")).isEqualTo("1");

        // Elle yazılan adet ve fiyat yeniden hesaplanır.
        form.set("lines[0].quantity", "4").set("lines[0].unitPrice", "3.000");
        form = press(form, "recalc");
        assertThat(html).contains("12.000,00 TL");

        // Satır kaldırılır; öbür satır yerine kayar.
        form = addProduct(form, "balans", service);
        form = press(form, "remove:0");
        assertThat(form.get("lines[0].productId")).isEqualTo(Long.toString(service));
        assertThat(form.has("lines[1].productId")).isFalse();
        form = press(form, "remove:0");
        assertThat(html).contains("Henüz ürün eklenmedi");

        assertThat(saleCount()).isZero();
        assertThat(quantityOf(tire)).isEqualTo(10);
    }

    @Test
    void pressingEnterInAField_recalculates_insteadOfSaving() throws Exception {
        HtmlForm form = addProduct(open(), "balans", service);

        // Tarayıcı, alanda Enter'a basılınca formun ilk gönder düğmesini tetikler. O düğme
        // formu kayıt adresine değil sepet güncelleme adresine göndermeli.
        assertThat(form.buttons().get(0)).isEqualTo("recalc");
        Matcher firstButton = Pattern.compile("<form id=\"satis-formu\".*?(<button\\b[^>]*>)", Pattern.DOTALL)
                .matcher(html);
        assertThat(firstButton.find()).isTrue();
        assertThat(firstButton.group(1)).contains("type=\"submit\"").contains("value=\"recalc\"")
                .contains("formaction=\"/satis/yeni/guncelle\"").contains("hx-post=\"/satis/yeni/guncelle\"");
        press(form, "recalc");

        assertThat(saleCount()).isZero();
    }

    @Test
    void searchResults_stayVisible_whenTheFormIsRedrawn() throws Exception {
        // Arama kutusunda "Ara"ya basmak formu yeniden hesaplar; sonuçlar kaybolmamalı.
        HtmlForm form = update(open().set("customerQuery", "34abc").set("productQuery", "balans"), "recalc");

        assertThat(form.buttons()).contains("vehicle:" + vehicleId, "customer:" + customerId, "add:" + service);
        // Müşteri seçilince müşteri sonuçları gizlenir; ürün eklenince ürün kutusu boşalır.
        form = update(form, "vehicle:" + vehicleId);
        assertThat(form.buttons()).doesNotContain("customer:" + customerId).contains("add:" + service);
        form = update(form, "add:" + service);
        assertThat(form.buttons()).doesNotContain("add:" + service);
    }

    @Test
    void searchEndpoints_withoutHtmx_returnTheWholePage() throws Exception {
        String customers = mvc.perform(get("/satis/yeni/musteriler").param("customerQuery", "34abc").session(staff))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(HtmlForm.of(customers, FORM).buttons()).contains("vehicle:" + vehicleId);
        assertThat(HtmlForm.of(customers, FORM).get("customerQuery")).isEqualTo("34abc");

        String products = mvc.perform(get("/satis/yeni/urunler").param("productQuery", "balans").session(staff))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(HtmlForm.of(products, FORM).buttons()).contains("add:" + service);
        assertThat(products).contains("<html");
    }

    @Test
    void htmxUpdate_returnsOnlyTheForm() throws Exception {
        HtmlForm form = open();

        String fragment = mvc.perform(form.post("/satis/yeni/guncelle").param("op", "add:" + service)
                        .header("HX-Request", "true").session(staff).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(fragment.strip()).startsWith("<form id=\"satis-formu\"").endsWith("</form>");
        assertThat(fragment).doesNotContain("<html").doesNotContain("Çıkış");
        assertThat(HtmlForm.of(fragment, FORM).get("lines[0].productId")).isEqualTo(Long.toString(service));
    }

    @Test
    void priceCanBeChangedAtSaleTime_byStaff() throws Exception {
        HtmlForm form = addProduct(open(), "2055516", tire);
        form.set("lines[0].quantity", "2").set("lines[0].unitPrice", "3.000");

        long saleId = saved(form);

        assertThat(inShop(() -> sales.get(saleId)).getTotalGross()).isEqualByComparingTo("6000.00");
        assertThat(inShop(() -> sales.items(saleId)).get(0).getUnitPriceGross()).isEqualByComparingTo("3000.00");
        assertThat(inShop(() -> products.get(tire)).getSalePriceGross()).isEqualByComparingTo("3250.00");
    }

    @Test
    void sellingMoreThanStock_warns_butIsNotBlocked() throws Exception {
        HtmlForm form = addProduct(open(), "2055516", tire);
        form.set("lines[0].quantity", "13");
        form = press(form, "recalc");
        assertThat(html).contains("Stokta 10 var");

        saved(form);

        assertThat(quantityOf(tire)).isEqualTo(-3);
    }

    @Test
    void productSearch_showsSalePriceAndStock_andNoscriptFallbackWorks() throws Exception {
        String hits = productHits("2055516");
        assertThat(hits).contains("Lassa Snoways 4 205/55 R16 91H").contains("3.250,00 TL").contains("10 adet")
                .doesNotContain("<html");
        assertThat(productHits("balans")).contains("Balans ayarı").contains("Hizmet");
        assertThat(productHits("bulunmaz")).contains("Ürün bulunamadı.");
        assertThat(HtmlForm.buttons(productHits("bulunmaz"))).isEmpty();

        // htmx yoksa: "Ürün ara" düğmesi tam sayfayı sonuçlarla döndürür.
        HtmlForm form = open().set("productQuery", "lassa");
        form = press(form, "search-product");
        assertThat(form.buttons()).contains("add:" + tire);
        assertThat(form.get("productQuery")).isEqualTo("lassa");
    }

    // --- Pasif ürün ---

    @Test
    void inactiveProduct_isNotFound_andCannotBeAdded() throws Exception {
        deactivateService();

        assertThat(HtmlForm.buttons(productHits("balans"))).doesNotContain("add:" + service);
        HtmlForm form = update(open(), "add:" + service);

        assertThat(html).contains("Balans ayarı satıştan kaldırılmış (pasif).");
        assertThat(form.has("lines[0].productId")).isFalse();
    }

    @Test
    void productDeactivatedWhileInTheCart_isMarked_andTheSaleIsRefusedUntilTheLineIsRemoved() throws Exception {
        HtmlForm form = addProduct(addProduct(open(), "2055516", tire), "balans", service);
        deactivateService();

        form = press(form, "recalc");
        assertThat(html).contains("Satıştan kaldırıldı");
        refused(form, "Balans ayarı satıştan kaldırılmış (pasif). Satırı silin ya da ürünü Stok ekranından yeniden etkinleştirin.");
        assertThat(saleCount()).isZero();

        long saleId = saved(press(form, "remove:1"));
        assertThat(inShop(() -> sales.items(saleId))).extracting(SaleItem::getProductId).containsExactly(tire);
    }

    // --- Müşteri ---

    @Test
    void customerSearch_findsByPlateNameAndPhone_andOffersVehicleFirst() throws Exception {
        String byPlate = customerHits("34abc");
        assertThat(HtmlForm.buttons(byPlate)).containsExactly("vehicle:" + vehicleId, "customer:" + customerId);
        assertThat(byPlate).contains("34 ABC 123").contains("Hasan Öztürk").contains("araçsız seç")
                .doesNotContain("<html");

        assertThat(HtmlForm.buttons(customerHits("hasan"))).contains("vehicle:" + vehicleId);
        assertThat(HtmlForm.buttons(customerHits("0532 111"))).contains("customer:" + customerId);
        assertThat(customerHits("kimse")).contains("Kayıtlı müşteri bulunamadı");

        // htmx yoksa: "Müşteri ara" düğmesi tam sayfayı sonuçlarla döndürür.
        HtmlForm form = open().set("customerQuery", "34 abc 123");
        form = press(form, "search-customer");
        assertThat(form.buttons()).contains("vehicle:" + vehicleId);
    }

    @Test
    void choosingAVehicle_bringsItsCustomer_andTheSaleIsLinkedToBoth() throws Exception {
        HtmlForm form = update(open(), "vehicle:" + vehicleId);
        assertThat(form.get("vehicleId")).isEqualTo(Long.toString(vehicleId));
        assertThat(form.get("customerId")).isEqualTo(Long.toString(customerId));
        assertThat(form.has("customerQuery")).as("arama kutusu kapanır").isFalse();
        assertThat(html).contains("Hasan Öztürk").contains("34 ABC 123").contains("0532 111 22 33");

        long saleId = saved(addProduct(form, "balans", service));

        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getCustomerId()).isEqualTo(customerId);
        assertThat(sale.getVehicleId()).isEqualTo(vehicleId);
        assertThat(paymentsOf(saleId).get(0).getCustomerId()).isEqualTo(customerId);
    }

    /** Başka ekrandan (ör. lastik otelinde teslim) araç seçili açılır: {@code /satis/yeni?arac=}. */
    @Test
    void openingWithAVehicle_choosesTheVehicleAndItsOwner() throws Exception {
        HtmlForm form = openAt("/satis/yeni?arac=" + vehicleId);

        assertThat(form.get("vehicleId")).isEqualTo(Long.toString(vehicleId));
        assertThat(form.get("customerId")).isEqualTo(Long.toString(customerId));
        assertThat(form.has("customerQuery")).as("arama kutusu kapalı").isFalse();
        assertThat(form.get("requestId")).isNotEmpty();
        assertThat(html).contains("Hasan Öztürk").contains("34 ABC 123").contains("Değiştir");

        long saleId = saved(addProduct(form, "balans", service));

        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getCustomerId()).isEqualTo(customerId);
        assertThat(sale.getVehicleId()).isEqualTo(vehicleId);
    }

    @Test
    void openingWithACustomer_choosesTheCustomerWithoutVehicle() throws Exception {
        HtmlForm form = openAt("/satis/yeni?musteri=" + customerId);

        assertThat(form.get("customerId")).isEqualTo(Long.toString(customerId));
        assertThat(form.get("vehicleId")).isEmpty();
        assertThat(html).contains("Hasan Öztürk");
        // Satışta araç zorunlu değildir: araç plakası sorulmaz.
        assertThat(form.has("newPlate")).isFalse();

        long saleId = saved(addProduct(form, "balans", service));

        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getCustomerId()).isEqualTo(customerId);
        assertThat(sale.getVehicleId()).isNull();
    }

    @Test
    void openingWithAnUnknownVehicleOrCustomer_is404() throws Exception {
        mvc.perform(get("/satis/yeni").param("arac", "999999999").session(staff)).andExpect(status().isNotFound());
        mvc.perform(get("/satis/yeni").param("musteri", "999999999").session(staff)).andExpect(status().isNotFound());
        mvc.perform(get("/satis/yeni").param("arac", "abc").session(staff)).andExpect(status().isBadRequest());
    }

    @Test
    void choosingACustomerWithoutVehicle_andChangingTheChoice() throws Exception {
        HtmlForm form = update(open(), "customer:" + customerId);
        assertThat(form.get("customerId")).isEqualTo(Long.toString(customerId));
        assertThat(form.get("vehicleId")).isEmpty();

        HtmlForm cleared = press(form, "clear-customer");
        assertThat(cleared.has("customerId")).isFalse();
        assertThat(cleared.has("customerQuery")).isTrue();

        long saleId = saved(addProduct(form, "balans", service));
        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getCustomerId()).isEqualTo(customerId);
        assertThat(sale.getVehicleId()).isNull();
    }

    @Test
    void whenAVehicleIsChosen_theCustomerComesFromTheVehicle_notFromTheForm() throws Exception {
        long other = fixtures.createCustomer(shop, "Başka Müşteri");
        HtmlForm form = addProduct(update(open(), "vehicle:" + vehicleId), "balans", service);
        form.set("customerId", Long.toString(other));

        long saleId = saved(form);

        assertThat(inShop(() -> sales.get(saleId)).getCustomerId()).isEqualTo(customerId);
    }

    @ParameterizedTest
    @CsvSource({ "34 abc 99, newPlate, 34 ABC 99", "0535 987 65 43, newCustomerPhone, 0535 987 65 43",
            "Ali Veli, newCustomerName, Ali Veli" })
    void newCustomer_movesTheTypedTextToTheRightField(String typed, String field, String expected) throws Exception {
        HtmlForm form = open().set("customerQuery", typed);

        form = press(form, "new-customer");

        assertThat(form.get("newCustomer")).isEqualTo("true");
        assertThat(form.get(field)).isEqualTo(expected);
        assertThat(form.has("customerQuery")).isFalse();
        // "Vazgeç" arama kutusuna döndürür.
        assertThat(press(form, "clear-customer").has("newCustomer")).isFalse();
    }

    // --- Veresiye ---

    @Test
    void creditSale_withNewCustomer_savesCustomerVehicleSaleAndThePartPaidNow() throws Exception {
        HtmlForm form = press(open(), "new-customer");
        form.set("newCustomerName", "Zeynep Kara").set("newCustomerPhone", "0535 987 65 43").set("newPlate", "35 zk 4567");
        form = addProduct(form, "2055516", tire);
        form.set("lines[0].quantity", "2").set("payment", "CREDIT").set("paidNow", "1.000").set("paidNowMethod", "CARD");

        long saleId = saved(form);

        List<Customer> created = inShop(() -> customers.findByPhone("5359876543"));
        assertThat(created).hasSize(1);
        assertThat(created.get(0).getFullName()).isEqualTo("Zeynep Kara");
        Vehicle vehicle = inShop(() -> vehicles.findByPlate("35ZK4567")).orElseThrow();
        assertThat(vehicle.getCustomerId()).isEqualTo(created.get(0).getId());
        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getCustomerId()).isEqualTo(created.get(0).getId());
        assertThat(sale.getVehicleId()).isEqualTo(vehicle.getId());
        assertThat(sale.getTotalGross()).isEqualByComparingTo("6500.00");
        List<Payment> payments = paymentsOf(saleId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getAmount()).isEqualByComparingTo("1000.00");
        assertThat(payments.get(0).getMethod()).isEqualTo(PaymentMethod.CARD);
        assertThat(payments.get(0).getCustomerId()).isEqualTo(created.get(0).getId());
        assertThat(quantityOf(tire)).isEqualTo(8);
    }

    @Test
    void creditSale_withNothingPaidNow_writesNoPayment() throws Exception {
        HtmlForm form = addProduct(update(open(), "customer:" + customerId), "2055516", tire);
        form.set("payment", "CREDIT");

        long saleId = saved(form);

        assertThat(paymentsOf(saleId)).isEmpty();
        assertThat(inShop(() -> sales.get(saleId)).getCustomerId()).isEqualTo(customerId);
        assertThat(quantityOf(tire)).isEqualTo(9);
    }

    @Test
    void creditSale_withoutCustomer_isRefused_andTheCartIsKept() throws Exception {
        HtmlForm form = addProduct(open(), "2055516", tire);
        form.set("payment", "CREDIT");

        HtmlForm shown = refused(form, "Veresiye satış için müşteri seçin ya da yeni müşteri girin");

        assertThat(shown.get("lines[0].productId")).isEqualTo(Long.toString(tire));
        assertThat(shown.get("payment")).isEqualTo("CREDIT");
        assertThat(shown.get("requestId")).isEqualTo(form.get("requestId"));
        assertThat(saleCount()).isZero();
        assertThat(quantityOf(tire)).isEqualTo(10);
    }

    @Test
    void amountPaidNow_mustBeANumber_notMoreThanTheTotal_andHaveAMethod() throws Exception {
        HtmlForm form = addProduct(update(open(), "customer:" + customerId), "balans", service);
        form.set("payment", "CREDIT");

        refused(form.set("paidNow", "150,01"), "Şimdi alınan tutar satış tutarından büyük olamaz");
        refused(form.set("paidNow", "yüz"), "Şimdi alınan tutarı rakamla yazın, ör. 1.000");
        refused(form.set("paidNow", "100").set("paidNowMethod", "CREDIT"),
                "Alınan tutarın yöntemini seçin: Nakit, Kart ya da Havale");
        assertThat(saleCount()).isZero();

        // Tutarın tamamı şimdi alınabilir.
        long saleId = saved(form.set("paidNow", "150").set("paidNowMethod", "TRANSFER"));
        assertThat(paymentsOf(saleId).get(0).getAmount()).isEqualByComparingTo("150.00");
        assertThat(paymentsOf(saleId).get(0).getMethod()).isEqualTo(PaymentMethod.TRANSFER);
    }

    // --- Yeni müşteri doğrulaması ---

    @Test
    void newCustomer_needsAName_andValidPhoneAndPlate() throws Exception {
        HtmlForm form = addProduct(press(open(), "new-customer"), "balans", service);

        refused(form, "Müşterinin adı boş olamaz");
        form.set("newCustomerName", "Zeynep Kara");
        refused(form.set("newCustomerPhone", "123"), "Telefonu alan koduyla yazın, ör. 0532 123 45 67");
        form.set("newCustomerPhone", "");
        HtmlForm shown = refused(form.set("newPlate", "!!"), "Plaka 2-10 harf ve rakamdan oluşmalı, ör. 34 ABC 123");

        assertThat(shown.get("newCustomer")).as("yeni müşteri alanları açık kalır").isEqualTo("true");
        assertThat(shown.get("newCustomerName")).isEqualTo("Zeynep Kara");
        assertThat(saleCount()).isZero();
        assertThat(customerCount()).isEqualTo(1);
    }

    @Test
    void newCustomerWithARegisteredPlate_isRefused_andNeitherCustomerNorSaleIsWritten() throws Exception {
        HtmlForm form = addProduct(press(open(), "new-customer"), "2055516", tire);
        form.set("newCustomerName", "Zeynep Kara").set("newPlate", "34 ABC 123");

        refused(form, "Bu plaka kayıtlı: 34 ABC 123 (Hasan Öztürk). Yeni müşteri yerine o kaydı seçin.");

        assertThat(customerCount()).isEqualTo(1);
        assertThat(saleCount()).isZero();
        assertThat(quantityOf(tire)).isEqualTo(10);
    }

    // --- Geçersiz formlar ---

    @Test
    void emptyCart_isRefused() throws Exception {
        refused(open(), "Satılan ürün ya da hizmet ekleyin.");

        assertThat(saleCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "-1", "abc", "10001", "1,5", "" })
    void invalidQuantity_isRefused(String quantity) throws Exception {
        HtmlForm form = addProduct(open(), "2055516", tire);

        refused(form.set("lines[0].quantity", quantity), "Adet 1 ile 10.000 arasında bir sayı olmalı");

        assertThat(saleCount()).isZero();
        assertThat(quantityOf(tire)).isEqualTo(10);
    }

    @ParameterizedTest
    @ValueSource(strings = { "abc", "-5", "", "1.2.3,4,5" })
    void invalidPrice_isRefused(String price) throws Exception {
        HtmlForm form = addProduct(open(), "2055516", tire);

        refused(form.set("lines[0].unitPrice", price), "Fiyatı rakamla yazın, ör. 3.250");

        assertThat(saleCount()).isZero();
    }

    @Test
    void unknownPaymentChoice_andTooLongNote_areRefused() throws Exception {
        HtmlForm form = addProduct(open(), "balans", service);

        refused(form.set("payment", "BITCOIN"), "Ödeme biçimini seçin: Nakit, Kart, Havale ya da Veresiye");
        refused(form.set("payment", "CASH").set("note", "x".repeat(501)), "Not en fazla 500 karakter olabilir");
        assertThat(saleCount()).isZero();

        long saleId = saved(form.set("note", "Jantlar müşteride kaldı"));
        assertThat(inShop(() -> sales.get(saleId)).getNote()).isEqualTo("Jantlar müşteride kaldı");
    }

    @Test
    void unknownProductOrCustomer_is404_andNothingIsWritten() throws Exception {
        HtmlForm form = addProduct(open(), "balans", service);

        mvc.perform(open().post("/satis/yeni/guncelle").param("op", "add:999999999").session(staff).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(open().post("/satis/yeni/guncelle").param("op", "customer:999999999").session(staff).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(open().post("/satis/yeni/guncelle").param("op", "vehicle:999999999").session(staff).with(csrf()))
                .andExpect(status().isNotFound());
        save(form.set("customerId", "999999999")).andExpect(status().isNotFound());
        save(open().set("lines[0].productId", "999999999").set("lines[0].quantity", "1")
                .set("lines[0].unitPrice", "10")).andExpect(status().isNotFound());

        assertThat(saleCount()).isZero();
    }

    @Test
    void malformedForm_isRefused_withoutServerError() throws Exception {
        // Olmayan satır dizini: sunucu hatası değil, geçersiz istek.
        for (String field : new String[] { "lines[1000].productId", "lines[-1].productId" }) {
            mvc.perform(open().post("/satis/yeni/guncelle").param("op", "recalc").param(field, Long.toString(service))
                    .session(staff).with(csrf())).andExpect(status().isBadRequest());
            mvc.perform(open().post("/satis").param(field, Long.toString(service)).session(staff).with(csrf()))
                    .andExpect(status().isBadRequest());
        }

        // Sayı olmayan kimlik: sepet ekranı bozulmaz, kayıtta açık bir ileti çıkar.
        HtmlForm form = addProduct(open(), "balans", service);
        update(form.set("customerId", "abc"), "recalc");
        refused(form, "Form okunamadı. Sayfayı yenileyip satışı yeniden girin.");
        refused(open().set("lines[0].productId", "abc").set("lines[0].quantity", "1").set("lines[0].unitPrice", "10"),
                "Satılan ürün ya da hizmet ekleyin.");
        // Çok büyük sayılar da sunucu hatası vermez.
        update(open(), "add:99999999999999999999");
        refused(addProduct(open(), "balans", service).set("lines[0].quantity", "99999999999999999999"),
                "Adet 1 ile 10.000 arasında bir sayı olmalı");

        assertThat(saleCount()).isZero();
    }

    @Test
    void unknownCartButton_isIgnored() throws Exception {
        HtmlForm form = addProduct(open(), "balans", service);

        for (String op : new String[] { "inc:7", "remove:-1", "dec:x", "add:", "bilinmeyen" }) {
            HtmlForm after = update(form, op);
            assertThat(after.get("lines[0].quantity")).as(op).isEqualTo("1");
            assertThat(after.has("lines[1].productId")).as(op).isFalse();
        }
    }

    // --- Tekrar koruması ---

    @Test
    void submittingTheSameFormTwice_writesOneSale_andOneNewCustomer() throws Exception {
        HtmlForm form = press(open(), "new-customer");
        form.set("newCustomerName", "Zeynep Kara").set("newCustomerPhone", "0535 987 65 43");
        form = addProduct(form, "2055516", tire);
        form.set("payment", "CREDIT");

        long saleId = saved(form);
        save(form)
                .andExpect(redirectedUrl("/satislar/" + saleId))
                .andExpect(flash().attribute("notice", "Bu satış zaten kaydedilmişti; ikinci kez işlenmedi."));

        assertThat(saleCount()).isEqualTo(1);
        assertThat(inShop(() -> customers.findByPhone("5359876543"))).hasSize(1);
        assertThat(quantityOf(tire)).isEqualTo(9);
    }

    @Test
    void sameFormSentTwiceAtTheSameMoment_writesOneSale() throws Exception {
        HtmlForm form = press(open(), "new-customer");
        form.set("newCustomerName", "Zeynep Kara").set("newPlate", "35 ZK 4567");
        form = addProduct(form, "2055516", tire);
        HtmlForm ready = form;

        List<String> locations = runConcurrently(4, () -> save(ready).andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl());

        assertThat(locations).hasSize(4).containsOnly(locations.get(0));
        assertThat(saleCount()).isEqualTo(1);
        assertThat(customerCount()).isEqualTo(2);
        assertThat(quantityOf(tire)).isEqualTo(9);
    }

    @Test
    void twoFormsWithTheSameNewPlateAtTheSameMoment_saveOne_andTellTheOther() throws Exception {
        List<HtmlForm> forms = new ArrayList<>();
        for (String name : new String[] { "Birinci Müşteri", "İkinci Müşteri" }) {
            HtmlForm form = press(open(), "new-customer");
            form.set("newCustomerName", name).set("newPlate", "35 ZK 4567");
            forms.add(addProduct(form, "balans", service));
        }
        AtomicInteger next = new AtomicInteger();

        List<Integer> statuses = runConcurrently(2, () -> save(forms.get(next.getAndIncrement()))
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(302, 200);
        assertThat(saleCount()).isEqualTo(1);
        assertThat(customerCount()).isEqualTo(2);
    }

    @Test
    void eachOpenedForm_getsItsOwnRequestId() throws Exception {
        String first = open().get("requestId");
        String second = open().get("requestId");

        assertThat(first).isNotEqualTo(second);

        long firstSale = saved(addProduct(open(), "balans", service));
        long secondSale = saved(addProduct(open(), "balans", service));
        assertThat(firstSale).isNotEqualTo(secondSale);
        assertThat(inShop(() -> sales.get(secondSale)).getSaleNo()).isEqualTo(2);
    }

    // --- Erişim ---

    @Test
    void newSale_needsLogin_andCsrfToken() throws Exception {
        mvc.perform(get("/satis/yeni")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/giris"));
        mvc.perform(post("/satis").with(csrf())).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/giris"));

        HtmlForm form = addProduct(open(), "balans", service);
        mvc.perform(form.post("/satis").session(staff)).andExpect(redirectedUrl("/giris?sure"));
        assertThat(saleCount()).isZero();
    }

    @Test
    void homeScreen_linksToNewSale_andMenuToSales() throws Exception {
        String home = mvc.perform(get("/").session(staff)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(home).contains("href=\"/satis/yeni\"").contains("href=\"/satislar\"");
    }

    // --- Yardımcılar ---

    /** Yeni satış sayfasını açar. */
    private HtmlForm open() throws Exception {
        return openAt("/satis/yeni");
    }

    /** Yeni satış sayfasını verilen adresle (ör. {@code ?arac=}) açar. */
    private HtmlForm openAt(String url) throws Exception {
        html = mvc.perform(get(url).session(staff)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return HtmlForm.of(html, FORM);
    }

    /** Formda görünen bir düğmeye basar; dönen sayfadaki formu verir. */
    private HtmlForm press(HtmlForm form, String op) throws Exception {
        assertThat(form.buttons()).as("formda bu düğme olmalı").contains(op);
        return update(form, op);
    }

    /** Formu verilen işlemle gönderir (htmx olmadan, tam sayfa döner). */
    private HtmlForm update(HtmlForm form, String op) throws Exception {
        html = mvc.perform(form.post("/satis/yeni/guncelle").param("op", op).session(staff).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return HtmlForm.of(html, FORM);
    }

    /** Ürünü yazarak arar, sonuçlardaki "ekle" düğmesine basar. */
    private HtmlForm addProduct(HtmlForm form, String query, long productId) throws Exception {
        assertThat(HtmlForm.buttons(productHits(query))).as("arama sonucunda ürün olmalı").contains("add:" + productId);
        return update(form.set("productQuery", query), "add:" + productId);
    }

    private String productHits(String query) throws Exception {
        return mvc.perform(get("/satis/yeni/urunler").param("productQuery", query)
                        .header("HX-Request", "true").session(staff))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String customerHits(String query) throws Exception {
        return mvc.perform(get("/satis/yeni/musteriler").param("customerQuery", query)
                        .header("HX-Request", "true").session(staff))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private ResultActions save(HtmlForm form) throws Exception {
        return mvc.perform(form.post("/satis").session(staff).with(csrf()));
    }

    /** Formu kaydeder; satışın kimliğini döndürür. */
    private long saved(HtmlForm form) throws Exception {
        String location = save(form)
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("notice", "Satış kaydedildi."))
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(location).matches("/satislar/\\d+");
        return Long.parseLong(location.substring("/satislar/".length()));
    }

    /** Form kaydedilmez; sayfa verilen iletiyle yeniden gösterilir. Dönen formu verir. */
    private HtmlForm refused(HtmlForm form, String message) throws Exception {
        html = save(form).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains(message);
        return HtmlForm.of(html, FORM);
    }

    /** Görevi verilen sayıda iş parçacığında aynı anda başlatır, sonuçlarını döndürür. */
    private static <T> List<T> runConcurrently(int threads, Callable<T> task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private void deactivateService() {
        inShop(() -> {
            products.update(service, new ProductData(ProductKind.SERVICE, "Balans ayarı", null, new BigDecimal("150"),
                    new BigDecimal("20"), null, 0, null), false);
            return null;
        });
    }

    private List<Payment> paymentsOf(long saleId) {
        return inShop(() -> paymentRepository.findBySaleIdOrderById(saleId));
    }

    private int quantityOf(long productId) {
        return inShop(() -> products.get(productId).getQuantity());
    }

    private long saleCount() {
        return inShop(() -> saleRepository.count());
    }

    private long customerCount() {
        return inShop(() -> customerRepository.count());
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
