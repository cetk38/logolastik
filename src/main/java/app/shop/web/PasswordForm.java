package app.shop.web;

import app.shop.user.UserService;

import org.springframework.validation.Errors;

/**
 * Kişinin kendi parolasını değiştirmesi. Alanlar ham bağlanır (bkz. {@code PasswordController}):
 * girişte parola olduğu gibi karşılaştırıldığı için baştaki ya da sondaki boşluk da parolanın
 * parçasıdır.
 */
public class PasswordForm {

    private String currentPassword;
    private String newPassword;
    private String newPasswordAgain;

    public void validate(Errors errors) {
        if (currentPassword == null || currentPassword.isEmpty()) {
            errors.rejectValue("currentPassword", "required", "Şu anki parolanızı yazın");
        }
        if (newPassword == null || newPassword.isEmpty()) {
            errors.rejectValue("newPassword", "required", "Yeni parola boş olamaz");
        } else if (newPassword.length() < UserService.MIN_PASSWORD_LENGTH) {
            errors.rejectValue("newPassword", "tooShort",
                    "Yeni parola en az " + UserService.MIN_PASSWORD_LENGTH + " karakter olmalı");
        } else if (UserService.tooLong(newPassword)) {
            errors.rejectValue("newPassword", "tooLong", "Yeni parola çok uzun; daha kısa bir parola seçin");
        } else if (!newPassword.equals(newPasswordAgain)) {
            errors.rejectValue("newPasswordAgain", "mismatch", "İki yeni parola aynı değil; yeniden yazın");
        }
    }

    public String getCurrentPassword() {
        return currentPassword;
    }

    public void setCurrentPassword(String currentPassword) {
        this.currentPassword = currentPassword;
    }

    public String getNewPassword() {
        return newPassword;
    }

    public void setNewPassword(String newPassword) {
        this.newPassword = newPassword;
    }

    public String getNewPasswordAgain() {
        return newPasswordAgain;
    }

    public void setNewPasswordAgain(String newPasswordAgain) {
        this.newPasswordAgain = newPasswordAgain;
    }

}
