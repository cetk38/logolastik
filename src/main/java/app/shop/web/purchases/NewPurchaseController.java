package app.shop.web.purchases;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import app.shop.auth.AppUserPrincipal;
import app.shop.common.Money;
import app.shop.product.Product;
import app.shop.product.ProductKind;
import app.shop.product.ProductService;
import app.shop.purchase.NewPurchase;
import app.shop.purchase.PurchaseService;
import app.shop.purchase.Supplier;
import app.shop.purchase.SupplierService;
import app.shop.sale.SaleCalculator;
import app.shop.web.Htmx;
import app.shop.web.stock.StockCatalog;
import app.shop.web.stock.StockQuery;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Yeni alış (fatura formu). Yalnızca dükkân sahibi: alış fiyatı çalışana gösterilmez.
 * Satırlar formun içinde taşınır; ara düğmeler formu yeniden çizer, yalnızca "Kaydet" yazar.
 */
@Controller
class NewPurchaseController {

    static final String OWNER_ONLY = "hasRole('OWNER')";

    private static final String VIEW = "alis/yeni";
    private static final int MAX_HITS = 8;
    private static final String DUPLICATE = "Bu alış zaten kaydedilmişti; ikinci kez işlenmedi.";

    private final PurchaseService purchases;
    private final SupplierService suppliers;
    private final ProductService products;
    private final StockCatalog catalog;

    NewPurchaseController(PurchaseService purchases, SupplierService suppliers, ProductService products,
            StockCatalog catalog) {
        this.purchases = purchases;
        this.suppliers = suppliers;
        this.products = products;
        this.catalog = catalog;
    }

    /** Boş alış formu; {@code ?tedarikci={id}} ile tedarikçi seçili açılır. */
    @GetMapping("/alis/yeni")
    @PreAuthorize(OWNER_ONLY)
    String newPurchase(@RequestParam(name = "tedarikci", required = false) Long supplierId, Model model) {
        NewPurchaseForm form = newForm();
        if (supplierId != null) {
            form.setSupplierId(suppliers.get(supplierId).getId());
        }
        return fullPage(form, model);
    }

    /** Satırları değiştiren düğmeler ve alanlar. Veritabanına yazmaz; formu yeniden çizer. */
    @PostMapping("/alis/yeni/guncelle")
    @PreAuthorize(OWNER_ONLY)
    String update(@ModelAttribute("form") NewPurchaseForm form, BindingResult errors,
            @RequestParam(name = "op", required = false) String op, HttpServletRequest request, Model model) {
        form.dropEmptyLines();
        apply(form, op, errors, model);
        if (form.getProductQuery() != null && !model.containsAttribute("productHits")) {
            model.addAttribute("productHits", searchProducts(form.getProductQuery()));
            model.addAttribute("productSearched", true);
        }
        prepare(form, model);
        return Htmx.wantsFragment(request) ? VIEW + " :: form" : VIEW;
    }

    /** Ürün kutusuna yazdıkça: stok tutulan, satıştaki ürünler (hizmetler alışa girilmez). */
    @GetMapping("/alis/yeni/urunler")
    @PreAuthorize(OWNER_ONLY)
    String productHits(@RequestParam(name = "productQuery", required = false) String query,
            HttpServletRequest request, Model model) {
        model.addAttribute("productHits", searchProducts(query));
        model.addAttribute("productSearched", query != null);
        if (Htmx.wantsFragment(request)) {
            return VIEW + " :: urun-sonuclari";
        }
        NewPurchaseForm form = newForm();
        form.setProductQuery(query);
        return fullPage(form, model);
    }

    @PostMapping("/alis")
    @PreAuthorize(OWNER_ONLY)
    String save(@ModelAttribute("form") NewPurchaseForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, Model model, RedirectAttributes redirect) {
        form.dropEmptyLines();
        if (errors.hasErrors()) {
            errors.reject("form.malformed", "Form okunamadı. Sayfayı yenileyip alışı yeniden girin.");
        }
        UUID requestId = form.requestIdValue();
        // Tekrar gönderim denetimlerden önce yakalanır: ilk gönderim zaten kaydetmiş olabilir.
        Optional<Long> earlier = purchases.findByRequestId(requestId);
        if (earlier.isPresent()) {
            redirect.addFlashAttribute("notice", DUPLICATE);
            return "redirect:/alislar/" + earlier.get();
        }
        NewPurchase request = validate(form, errors, requestId);
        if (!errors.hasErrors()) {
            PurchaseService.Created created;
            try {
                created = purchases.create(request, user.id());
            } catch (DataIntegrityViolationException ex) {
                // Aynı anda gelen eş istek: ilki alışı yazdı, bu istek benzersizlik kuralına takıldı.
                long first = purchases.findByRequestId(requestId).orElseThrow(() -> ex);
                created = new PurchaseService.Created(first, true);
            }
            redirect.addFlashAttribute("notice", created.duplicate() ? DUPLICATE
                    : "Alış kaydedildi; stok girdi.");
            return "redirect:/alislar/" + created.purchaseId();
        }
        prepare(form, model);
        return VIEW;
    }

    private static NewPurchaseForm newForm() {
        NewPurchaseForm form = new NewPurchaseForm();
        form.setRequestId(UUID.randomUUID().toString());
        form.setInvoiceDate(LocalDate.now(PurchaseViews.ISTANBUL).toString());
        return form;
    }

    private String fullPage(NewPurchaseForm form, Model model) {
        model.addAttribute("form", form);
        prepare(form, model);
        return VIEW;
    }

    /** Ekranın hesaplanan hâli: tedarikçiler, satırlar, toplamlar ve vadenin varsayılanı. */
    private void prepare(NewPurchaseForm form, Model model) {
        List<Supplier> all = suppliers.all();
        model.addAttribute("suppliers", all);
        model.addAttribute("draft", draft(form));
        Supplier chosen = form.getSupplierId() == null ? null
                : all.stream().filter(supplier -> supplier.getId().equals(form.getSupplierId())).findFirst()
                        .orElse(null);
        LocalDate invoiceDate = form.invoiceDateValue().orElse(LocalDate.now(PurchaseViews.ISTANBUL));
        model.addAttribute("defaultDueDate", chosen == null ? null
                : invoiceDate.plusDays(chosen.getPaymentTermDays()));
        model.addAttribute("chosenSupplier", chosen);
    }

    /** Satırların görünümü ve toplamlar (satırlardan biri geçersizse toplam yok). */
    private Draft draft(NewPurchaseForm form) {
        List<LineView> lines = new ArrayList<>();
        List<SaleCalculator.Line> calculatorLines = new ArrayList<>();
        boolean allValid = true;
        for (NewPurchaseForm.Line line : form.getLines()) {
            Product product = products.get(line.getProductId());
            Optional<Integer> quantity = line.quantityValue();
            Optional<BigDecimal> cost = line.unitCostValue();
            BigDecimal lineTotal = null;
            if (quantity.isPresent() && cost.isPresent()) {
                try {
                    lineTotal = SaleCalculator.line(quantity.get(), cost.get(), product.getVatRate()).totalGross();
                    calculatorLines.add(new SaleCalculator.Line(quantity.get(), cost.get(), product.getVatRate()));
                } catch (IllegalArgumentException tooLarge) {
                    allValid = false;
                }
            } else {
                allValid = false;
            }
            lines.add(new LineView(product.getId(), product.getName(), product.getQuantity(), lineTotal));
        }
        SaleCalculator.Totals totals = null;
        if (allValid && !calculatorLines.isEmpty()) {
            try {
                totals = SaleCalculator.totals(calculatorLines);
            } catch (IllegalArgumentException tooLarge) {
                totals = null;
            }
        }
        return new Draft(lines, totals);
    }

    /**
     * Formu denetler ve hataları Türkçe iletilerle yazar.
     *
     * @return kaydedilecek alış; hata varsa {@code null}
     */
    private NewPurchase validate(NewPurchaseForm form, BindingResult errors, UUID requestId) {
        if (form.getSupplierId() == null) {
            errors.rejectValue("supplierId", "required", "Tedarikçiyi seçin");
        } else {
            // Başka dükkânın tedarikçisi: 404.
            suppliers.get(form.getSupplierId());
        }
        if (form.getDocumentNo() != null && form.getDocumentNo().length() > 30) {
            errors.rejectValue("documentNo", "tooLong", "Fatura no en fazla 30 karakter olabilir");
        }
        LocalDate today = LocalDate.now(PurchaseViews.ISTANBUL);
        Optional<LocalDate> invoiceDate = form.invoiceDateValue();
        if (invoiceDate.isEmpty()) {
            errors.rejectValue("invoiceDate", "invalid", "Fatura tarihini seçin");
        } else if (invoiceDate.get().isAfter(today)) {
            errors.rejectValue("invoiceDate", "future", "Fatura tarihi bugünden ileri olamaz");
        } else if (invoiceDate.get().isBefore(today.minusYears(2))) {
            errors.rejectValue("invoiceDate", "tooOld", "Fatura tarihi iki yıldan eski olamaz; tarihi kontrol edin");
        }
        Optional<NewPurchaseForm.PaymentChoice> choice = form.paymentChoice();
        if (choice.isEmpty()) {
            errors.rejectValue("payment", "required", "Ödemeyi seçin: Vadeli, Nakit, Kart ya da Havale");
        }
        LocalDate dueDate = null;
        if (choice.orElse(null) == NewPurchaseForm.PaymentChoice.TERM && form.getDueDate() != null) {
            Optional<LocalDate> due = form.dueDateValue();
            if (due.isEmpty()) {
                errors.rejectValue("dueDate", "invalid", "Vade tarihini seçin ya da boş bırakın");
            } else if (invoiceDate.isPresent() && due.get().isBefore(invoiceDate.get())) {
                errors.rejectValue("dueDate", "beforeInvoice", "Vade tarihi fatura tarihinden önce olamaz");
            } else if (invoiceDate.isPresent() && due.get().isAfter(invoiceDate.get().plusDays(365))) {
                errors.rejectValue("dueDate", "tooFar", "Vade en fazla bir yıl olabilir");
            } else {
                dueDate = due.get();
            }
        }

        List<NewPurchaseForm.Line> lines = form.getLines();
        if (lines.isEmpty()) {
            errors.reject("lines.empty", "Alınan ürünleri ekleyin.");
        } else if (lines.size() > NewPurchaseForm.MAX_LINES) {
            errors.reject("lines.tooMany", "Bir alışta en fazla " + NewPurchaseForm.MAX_LINES + " satır olabilir.");
        }
        List<NewPurchase.Line> requestLines = new ArrayList<>();
        List<SaleCalculator.Line> calculatorLines = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            NewPurchaseForm.Line line = lines.get(i);
            Product product = products.get(line.getProductId());
            Optional<Integer> quantity = line.quantityValue();
            Optional<BigDecimal> cost = line.unitCostValue();
            if (quantity.isEmpty()) {
                errors.rejectValue("lines[" + i + "].quantity", "invalid", "Adet 1 ile 10.000 arasında bir sayı olmalı");
            }
            if (cost.isEmpty()) {
                errors.rejectValue("lines[" + i + "].unitCost", "invalid", "Alış fiyatını rakamla yazın, ör. 2.500");
            }
            if (!product.tracksStock()) {
                errors.reject("product.service", product.getName() + " bir hizmet; alışa yalnızca stoklu ürünler girer.");
            } else if (!product.isActive()) {
                errors.reject("product.inactive", "%s pasif. Satırı silin ya da ürünü Stok ekranından etkinleştirin."
                        .formatted(product.getName()));
            }
            if (quantity.isPresent() && cost.isPresent()) {
                requestLines.add(new NewPurchase.Line(product.getId(), quantity.get(), cost.get()));
                calculatorLines.add(new SaleCalculator.Line(quantity.get(), cost.get(), product.getVatRate()));
            }
        }
        if (!errors.hasErrors()) {
            try {
                SaleCalculator.totals(calculatorLines);
            } catch (IllegalArgumentException tooLarge) {
                errors.reject("total.tooLarge", "Alış tutarı çok büyük. Adetleri ve fiyatları kontrol edin.");
            }
        }
        if (form.getNote() != null && form.getNote().length() > 500) {
            errors.rejectValue("note", "tooLong", "Not en fazla 500 karakter olabilir");
        }
        if (errors.hasErrors()) {
            return null;
        }
        return new NewPurchase(form.getSupplierId(), form.getDocumentNo(), invoiceDate.orElseThrow(), dueDate,
                choice.orElseThrow().method().orElse(null), requestLines, form.getNote(), requestId);
    }

    /** Satır düğmeleri: ekle, artır, azalt, sil, ürün ara; tanınmayan işlem yalnızca yeniden hesaplar. */
    private void apply(NewPurchaseForm form, String op, BindingResult errors, Model model) {
        if (op == null) {
            return;
        }
        String[] parts = op.split(":", 2);
        String argument = parts.length > 1 ? parts[1] : null;
        switch (parts[0]) {
            case "add" -> number(argument).ifPresent(productId -> addProduct(form, productId, errors));
            case "inc" -> line(form, argument).ifPresent(line -> changeQuantity(line, 1));
            case "dec" -> line(form, argument).ifPresent(line -> changeQuantity(line, -1));
            case "remove" -> line(form, argument).ifPresent(form.getLines()::remove);
            case "search-product" -> {
                model.addAttribute("productHits", searchProducts(form.getProductQuery()));
                model.addAttribute("productSearched", true);
            }
            default -> {
                // "recalc" ve tanınmayan işlemler: yalnızca yeniden hesaplanır.
            }
        }
    }

    /** Ürünü ekler; zaten varsa adedini artırır. Fiyat ürünün son alış fiyatıyla dolar. */
    private void addProduct(NewPurchaseForm form, long productId, BindingResult errors) {
        Product product = products.get(productId);
        if (!product.tracksStock()) {
            errors.reject("product.service", product.getName() + " bir hizmet; alışa yalnızca stoklu ürünler girer.");
            return;
        }
        Optional<NewPurchaseForm.Line> existing = form.getLines().stream()
                .filter(line -> product.getId().equals(line.getProductId()))
                .findFirst();
        if (existing.isPresent()) {
            changeQuantity(existing.get(), 1);
        } else if (form.getLines().size() < NewPurchaseForm.MAX_LINES) {
            String cost = product.getPurchasePriceGross() == null ? null
                    : Money.formatPlain(product.getPurchasePriceGross());
            form.getLines().add(new NewPurchaseForm.Line(product.getId(), cost));
        }
        form.setProductQuery(null);
    }

    private static void changeQuantity(NewPurchaseForm.Line line, int change) {
        int current = line.quantityValue().orElse(1);
        int next = Math.max(1, Math.min(NewPurchaseForm.MAX_QUANTITY, current + change));
        line.setQuantity(Integer.toString(next));
    }

    private static Optional<Long> number(String text) {
        try {
            return text == null ? Optional.empty() : Optional.of(Long.parseLong(text));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

    private static Optional<NewPurchaseForm.Line> line(NewPurchaseForm form, String index) {
        return number(index)
                .filter(value -> value >= 0 && value < form.getLines().size())
                .map(value -> form.getLines().get(value.intValue()));
    }

    private List<StockCatalog.Item> searchProducts(String query) {
        if (query == null) {
            return List.of();
        }
        return catalog.search(new StockCatalog.Criteria(StockQuery.parse(query), null, null, false, false))
                .items().stream()
                .filter(item -> item.kind() != ProductKind.SERVICE)
                .limit(MAX_HITS)
                .toList();
    }

    /** @param totals toplamlar; satırlardan biri geçersizse ya da satır yoksa {@code null} */
    public record Draft(List<LineView> lines, SaleCalculator.Totals totals) {
    }

    /** @param stock ürünün şu anki stok adedi; @param lineTotal geçersizse {@code null} */
    public record LineView(long productId, String name, int stock, BigDecimal lineTotal) {
    }

}
