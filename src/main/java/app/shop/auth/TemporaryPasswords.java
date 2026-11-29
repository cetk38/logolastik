package app.shop.auth;

import java.security.SecureRandom;

/**
 * Geçici parola: yeni çalışana ya da parolası sıfırlanana verilir, bir kez gösterilir.
 * Telefonda kolay yazılsın diye küçük harf ve rakamdan oluşur; birbirine benzeyen
 * karakterler ({@code 0 o 1 l i}) kullanılmaz. 10 karakter, yaklaşık 49 bit.
 */
public final class TemporaryPasswords {

    public static final int LENGTH = 10;

    private static final char[] ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private TemporaryPasswords() {
    }

    public static String generate() {
        char[] password = new char[LENGTH];
        for (int i = 0; i < LENGTH; i++) {
            password[i] = ALPHABET[RANDOM.nextInt(ALPHABET.length)];
        }
        return new String(password);
    }

}
