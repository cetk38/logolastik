package app.shop.web.debts;

import java.math.BigDecimal;
import java.util.List;

import app.shop.ledger.Debtor;
import app.shop.ledger.LedgerService;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** Veresiye: borcu olan müşteriler, borcu büyükten küçüğe; en üstte toplam alacak. */
@Controller
class DebtController {

    private final LedgerService ledger;

    DebtController(LedgerService ledger) {
        this.ledger = ledger;
    }

    @GetMapping("/veresiye")
    String list(Model model) {
        List<Debtor> debtors = ledger.debtors();
        model.addAttribute("debtors", debtors);
        model.addAttribute("total", debtors.stream().map(Debtor::debt)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add));
        return "veresiye/liste";
    }

}
