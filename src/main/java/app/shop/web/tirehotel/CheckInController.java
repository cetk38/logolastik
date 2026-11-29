package app.shop.web.tirehotel;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import app.shop.auth.AppUserPrincipal;
import app.shop.common.PhoneNumbers;
import app.shop.customer.Customer;
import app.shop.customer.CustomerData;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.tirehotel.ShelfCodes;
import app.shop.tirehotel.TireStorageService;
import app.shop.vehicle.Plate;
import app.shop.vehicle.PlateAlreadyRegisteredException;
import app.shop.vehicle.VehicleService;
import app.shop.web.Htmx;
import app.shop.web.customers.ChosenCustomer;
import app.shop.web.customers.CustomerPicker;
import app.shop.web.customers.PickerConfig;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.dao.DataIntegrityViolationException;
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
 * Yeni emanet. Müşteri ve araç yeni satıştaki gibi plakayla bulunur ya da ekranda açılır;
 * emanet araca göre tutulduğu için araç zorunludur. Ara düğmeler formu
 * {@code /lastik-oteli/yeni/guncelle} adresine gönderir ve veritabanına yazmaz; yalnızca
 * "Kaydet" emaneti yazar.
 */
@Controller
class CheckInController {

    private static final String VIEW = "lastik-oteli/yeni";

    /** Müşteri seçim parçasının bu forma bağlanışı; emanette araç zorunludur. */
    private static final PickerConfig PICKER = new PickerConfig("emanet-formu", "/lastik-oteli/yeni/guncelle",
            "/lastik-oteli/yeni/musteriler", true);

    /** Araç plakasının veritabanındaki benzersizlik kuralı (V3). */
    private static final String PLATE_UNIQUE_CONSTRAINT = "vehicle_tenant_plate_key";

    private final StorageCheckIn checkIn;
    private final TireStorageService storages;
    private final CustomerPicker picker;
    private final CustomerService customers;
    private final VehicleService vehicles;
    private final StorageViews views;

    CheckInController(StorageCheckIn checkIn, TireStorageService storages, CustomerPicker picker,
            CustomerService customers, VehicleService vehicles, StorageViews views) {
        this.checkIn = checkIn;
        this.storages = storages;
        this.picker = picker;
        this.customers = customers;
        this.vehicles = vehicles;
        this.views = views;
    }

    /**
     * Boş emanet formu. Başka bir ekrandan müşteri ya da araç seçili açılabilir:
     * {@code ?arac={id}} aracı ve sahibini, {@code ?musteri={id}} müşteriyi seçer.
     *
     * @throws app.shop.common.NotFoundException araç ya da müşteri yoksa ya da başka dükkâna aitse
     */
    @GetMapping("/lastik-oteli/yeni")
    String newForm(@RequestParam(name = "arac", required = false) Long vehicleId,
            @RequestParam(name = "musteri", required = false) Long customerId, Model model) {
        StorageForm form = emptyForm();
        if (vehicleId != null) {
            picker.apply(form, "vehicle:" + vehicleId, model);
        } else if (customerId != null) {
            picker.apply(form, "customer:" + customerId, model);
            // Tek aracı varsa emanet o araca alınır; birden çoksa ekranda seçilir.
            var owned = vehicles.listForCustomer(customerId);
            if (owned.size() == 1) {
                picker.apply(form, "vehicle:" + owned.get(0).getId(), model);
            }
        }
        fillTireSizeFromVehicle(form, true);
        return fullPage(form, model);
    }

    /** Müşteri seçimini değiştiren düğmeler. Veritabanına yazmaz; formu yeniden çizer. */
    @PostMapping("/lastik-oteli/yeni/guncelle")
    String update(@ModelAttribute("form") StorageForm form, BindingResult errors,
            @RequestParam(name = "op", required = false) String op, HttpServletRequest request, Model model) {
        picker.apply(form, op, model);
        picker.keepSearchResults(form, model);
        // Araç seçildiyse (ya da değiştirildiyse) ebat o aracın kayıtlı ebadı olur.
        fillTireSizeFromVehicle(form, op != null && op.startsWith("vehicle:"));
        prepare(form, model);
        return Htmx.wantsFragment(request) ? VIEW + " :: form" : VIEW;
    }

    /** Müşteri kutusuna yazdıkça: plaka, ad ya da telefonla eşleşen müşteri ve araçlar. */
    @GetMapping("/lastik-oteli/yeni/musteriler")
    String customerHits(@RequestParam(name = "customerQuery", required = false) String query,
            HttpServletRequest request, Model model) {
        model.addAttribute("customerHits", picker.search(query));
        model.addAttribute("customerSearched", query != null);
        if (Htmx.wantsFragment(request)) {
            model.addAttribute("picker", PICKER);
            return "fragments/musteri-secimi :: musteri-sonuclari";
        }
        StorageForm form = emptyForm();
        form.setCustomerQuery(query);
        return fullPage(form, model);
    }

    @PostMapping("/lastik-oteli")
    String save(@ModelAttribute("form") StorageForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, Model model, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            // Bağlama hatası: gizli alanlardan biri okunamadı (elle bozulmuş ya da eksik gelen form).
            errors.reject("form.malformed", "Form okunamadı. Sayfayı yenileyip emaneti yeniden girin.");
        }
        validateCustomer(form, errors);
        form.validateDetails(errors);
        if (!errors.hasErrors()) {
            UUID requestId = form.requestIdValue();
            try {
                TireStorageService.Created created = register(form, requestId, user.id());
                if (created.duplicate()) {
                    redirect.addFlashAttribute("notice", "Bu emanet zaten kaydedilmişti; ikinci kez işlenmedi.");
                } else {
                    redirect.addFlashAttribute("notice", "Emanet kaydedildi. Etiketi yazdırıp takıma yapıştırın.");
                    redirect.addFlashAttribute("created", true);
                }
                return "redirect:/lastik-oteli/" + created.storageId();
            } catch (PlateAlreadyRegisteredException ex) {
                // Aynı form aynı anda iki kez geldiyse ilki aracı ve emaneti açmıştır.
                Optional<Long> first = storages.findByRequestId(requestId);
                if (first.isPresent()) {
                    redirect.addFlashAttribute("notice", "Bu emanet zaten kaydedilmişti; ikinci kez işlenmedi.");
                    return "redirect:/lastik-oteli/" + first.get();
                }
                Customer owner = customers.get(ex.existing().getCustomerId());
                errors.rejectValue("newPlate", "taken", "Bu plaka kayıtlı: %s (%s). Müşteri kutusunda plakayı arayıp o aracı seçin."
                        .formatted(Plate.format(ex.existing().getPlate()), owner.getFullName()));
            } catch (PlateTakenMeanwhileException ex) {
                errors.rejectValue("newPlate", "taken",
                        "Bu plaka az önce başka bir araca kaydedildi. Müşteri kutusunda plakayı arayıp o aracı seçin.");
            }
        }
        prepare(form, model);
        return VIEW;
    }

    private TireStorageService.Created register(StorageForm form, UUID requestId, long actorId) {
        CustomerData newCustomer = null;
        if (form.getVehicleId() == null && form.isNewCustomer()) {
            String phone = form.getNewCustomerPhone() == null ? null
                    : PhoneNumbers.normalize(form.getNewCustomerPhone()).orElseThrow();
            newCustomer = new CustomerData(form.getNewCustomerName(), phone, CustomerType.INDIVIDUAL, null, null);
        }
        String newPlate = form.getVehicleId() != null ? null : Plate.normalize(form.getNewPlate()).orElseThrow();
        Long customerId = form.getVehicleId() == null && !form.isNewCustomer() ? form.getCustomerId() : null;
        StorageCheckIn.CheckIn request = new StorageCheckIn.CheckIn(customerId, form.getVehicleId(), newCustomer,
                newPlate, form.toData(), requestId);
        try {
            return checkIn.register(request, actorId);
        } catch (DataIntegrityViolationException ex) {
            // Aynı anda gelen eş istek: ilki emaneti yazdı, bu istek benzersizlik kuralına takıldı.
            Optional<Long> existing = storages.findByRequestId(requestId);
            if (existing.isPresent()) {
                return new TireStorageService.Created(existing.get(), true);
            }
            // Başka bir form aynı anda aynı plakayla yeni araç açtı (ön denetimden kaçan yarış).
            String cause = ex.getMostSpecificCause().getMessage();
            if (cause != null && cause.contains(PLATE_UNIQUE_CONSTRAINT)) {
                throw new PlateTakenMeanwhileException();
            }
            throw ex;
        }
    }

    /**
     * Emanet araca göre tutulur: kayıtlı araç seçilir; ya da kayıtlı müşteri seçilip yeni aracın
     * plakası yazılır; ya da yeni müşteri plakasıyla girilir.
     */
    private static void validateCustomer(StorageForm form, BindingResult errors) {
        if (form.getVehicleId() != null) {
            return;
        }
        if (form.isNewCustomer()) {
            CustomerPicker.validateNewCustomer(form, errors);
            if (form.getNewPlate() == null) {
                errors.rejectValue("newPlate", "required", "Plaka boş olamaz; emanet araca göre tutulur");
            }
        } else if (form.getCustomerId() != null) {
            if (form.getNewPlate() == null) {
                errors.rejectValue("newPlate", "required", "Araç plakası boş olamaz; emanet araca göre tutulur");
            } else if (Plate.normalize(form.getNewPlate()).isEmpty()) {
                errors.rejectValue("newPlate", "invalid", "Plaka 2-10 harf ve rakamdan oluşmalı, ör. 34 ABC 123");
            }
        } else {
            errors.reject("customer.required",
                    "Müşteri ve aracı seçin: plakayı yazıp aracı seçin ya da yeni müşteri girin.");
        }
    }

    /**
     * Ebadı seçili aracın kayıtlı ebadıyla doldurur.
     *
     * @param vehicleJustChosen araç şimdi seçildi: aracın ebadı varsa yazılanın yerine geçer;
     *        değilse yalnızca ebat boşken doldurulur
     */
    private void fillTireSizeFromVehicle(StorageForm form, boolean vehicleJustChosen) {
        if (form.getVehicleId() == null || (!vehicleJustChosen && form.getTireSize() != null)) {
            return;
        }
        String size = vehicles.get(form.getVehicleId()).getTireSize();
        if (size != null) {
            form.setTireSize(size);
        }
    }

    private static StorageForm emptyForm() {
        StorageForm form = new StorageForm();
        form.setRequestId(UUID.randomUUID().toString());
        return form;
    }

    private String fullPage(StorageForm form, Model model) {
        model.addAttribute("form", form);
        prepare(form, model);
        return VIEW;
    }

    private void prepare(StorageForm form, Model model) {
        ChosenCustomer chosen = picker.chosen(form);
        model.addAttribute("chosen", chosen);
        model.addAttribute("picker", PICKER);
        if (chosen != null && chosen.vehicleId() == null) {
            model.addAttribute("chosenVehicles", vehicles.listForCustomer(chosen.id()));
        }
        // Form yeniden çizilince de (betik olmadan, kayıt hatasından sonra) raf uyarısı görünsün.
        model.addAttribute("shelfMates", ShelfCodes.normalize(form.getShelfCode())
                .map(code -> views.storedOnShelf(code, null))
                .orElse(List.of()));
    }

    private static final class PlateTakenMeanwhileException extends RuntimeException {
    }

}
