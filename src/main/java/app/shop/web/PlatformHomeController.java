package app.shop.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Platform yönetimi. Dükkân listesi ve abonelik işlemleri sonraki bir adımda eklenecek. */
@Controller
class PlatformHomeController {

    @GetMapping("/yonetim")
    String index() {
        return "yonetim/index";
    }

}
