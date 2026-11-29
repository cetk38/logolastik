package app.shop.web;

import app.shop.user.UserService;

import org.springframework.dao.DataIntegrityViolationException;

/** Giriş telefonu tüm dükkânlarda benzersizdir; çakışmayı hangi dükkânda olduğunu söylemeden bildirir. */
public final class PhoneTaken {

    public static final String MESSAGE = "Bu telefon numarası başka bir hesapta kullanılıyor; başka bir numara girin";

    private PhoneTaken() {
    }

    /** Hata, telefonun benzersizlik kuralından mı geliyor? */
    public static boolean is(DataIntegrityViolationException ex) {
        String message = ex.getMostSpecificCause().getMessage();
        return message != null && message.contains(UserService.PHONE_UNIQUE_CONSTRAINT);
    }

}
