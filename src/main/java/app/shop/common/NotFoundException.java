package app.shop.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * İstenen kayıt yok ya da başka bir dükkâna ait. İkisi de 404 döner (403 değil):
 * kaydın başka dükkânda var olduğu belli edilmez.
 */
@ResponseStatus(HttpStatus.NOT_FOUND)
public class NotFoundException extends RuntimeException {

    public NotFoundException() {
        super("Kayıt bulunamadı");
    }

}
