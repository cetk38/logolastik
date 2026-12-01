package app.shop.web;

import java.math.BigDecimal;
import java.util.List;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;
import app.shop.ledger.Debtor;
import app.shop.ledger.LedgerService;
import app.shop.purchase.PayablesService;
import app.shop.report.DailyReportService;
import app.shop.report.OverviewService;
import app.shop.web.stock.StockCatalog;
import app.shop.web.stock.StockQuery;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class HomeController {

    /** Genel bakıştaki kısa listelerin uzunluğu (borçlular, azalan stok). */
    static final int SHORT_LIST = 5;

    private final DailyReportService reports;
    private final OverviewService overview;
    private final LedgerService ledger;
    private final StockCatalog catalog;
    private final PayablesService payables;

    HomeController(DailyReportService reports, OverviewService overview, LedgerService ledger, StockCatalog catalog,
            PayablesService payables) {
        this.reports = reports;
        this.overview = overview;
        this.ledger = ledger;
        this.catalog = catalog;
        this.payables = payables;
    }

    /**
     * Ana ekran: dört ana işlem, bugünün özeti ve genel bakış. Aylık satış ve
     * tahsilat yalnızca sahibe gösterilir; çalışanın modeline hiç konmaz.
     */
    @GetMapping("/")
    String home(@AuthenticationPrincipal AppUserPrincipal user, Model model) {
        if (user.role() == Role.PLATFORM_ADMIN) {
            return "redirect:/yonetim";
        }
        model.addAttribute("today", reports.today());
        if (user.role() == Role.OWNER) {
            OverviewService.SalesOverview sales = overview.sales();
            model.addAttribute("sales", sales);
            model.addAttribute("chart", MonthlyChart.of(sales.months()));
            // Tedarikçilere borç ve vadeler: alış tarafı yalnızca sahibe.
            model.addAttribute("payables", payables.overview(java.time.LocalDate.now(DailyReportService.ISTANBUL)));
        }

        List<Debtor> debtors = ledger.debtors();
        BigDecimal receivable = debtors.stream().map(Debtor::debt).reduce(BigDecimal.ZERO, BigDecimal::add);
        model.addAttribute("debts", new Debts(receivable, debtors.size(),
                debtors.subList(0, Math.min(SHORT_LIST, debtors.size()))));

        StockCatalog.Result low = catalog.search(new StockCatalog.Criteria(StockQuery.parse(null), null, null, true, false));
        model.addAttribute("lowStock", new LowStock(low.items().size(), low.hasMore(),
                low.items().subList(0, Math.min(SHORT_LIST, low.items().size()))));

        model.addAttribute("topProducts", overview.topProducts());
        model.addAttribute("storedTires", overview.storedTires());
        return "ana-sayfa";
    }

    /** @param top borcu en büyük müşteriler */
    public record Debts(BigDecimal total, int count, List<Debtor> top) {
    }

    /**
     * @param count azalan ürün sayısı ({@code more} ise en az bu kadar)
     * @param more {@link StockCatalog#PAGE_SIZE}'dan fazla azalan ürün var
     */
    public record LowStock(int count, boolean more, List<StockCatalog.Item> top) {
    }

}
