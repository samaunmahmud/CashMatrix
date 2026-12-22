package com.expensetracker.expensetracker.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Encrypts secrets before they are stored (AES-256-GCM), so a leaked copy of the database doesn't open anyone's bank.
 *
 * The key comes from app.token-key, or from the JWT secret when that isn't set. It is derived with a label of its own,
 * so the key that signs logins is never the one that encrypts tokens.
 */
@Slf4j
@Component
public class TokenCipher {

    private static final String PREFIX = "enc:v1:";
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKey key;

    public TokenCipher(@Value("${app.token-key:}") String tokenKey, @Value("${jwt.secret}") String jwtSecret) {
        this.key = derive(tokenKey.isBlank() ? jwtSecret : tokenKey);
    }

    public static boolean isEncrypted(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    /** Different every time, even for the same text. Text that is already encrypted is left alone. */
    public String encrypt(String text) {
        if (text == null || isEncrypted(text)) return text;
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            byte[] sealed = cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(text.getBytes(StandardCharsets.UTF_8));
            byte[] both = ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed).array();
            return PREFIX + Base64.getEncoder().encodeToString(both);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Could not encrypt a stored secret", ex);
        }
    }

    /**
     * Text stored before encryption was added is returned as it is. So is text this key can't open (the key was changed):
     * the person's pages keep working, only their bank sync fails until they link the bank again, and putting the old key
     * back repairs it.
     */
    public String decrypt(String stored) {
        if (!isEncrypted(stored)) return stored;
        try {
            byte[] both = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (both.length <= NONCE_BYTES) throw new GeneralSecurityException("too short");
            byte[] nonce = Arrays.copyOf(both, NONCE_BYTES);
            byte[] text = cipher(Cipher.DECRYPT_MODE, nonce).doFinal(both, NONCE_BYTES, both.length - NONCE_BYTES);
            return new String(text, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            log.warn("A stored bank token can't be decrypted. Was APP_TOKEN_KEY or JWT_SECRET changed?");
            return stored;
        }
    }

    private Cipher cipher(int mode, byte[] nonce) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(ALGORITHM);
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        return cipher;
    }

    private static SecretKey derive(String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return new SecretKeySpec(mac.doFinal("cashmatrix bank tokens v1".getBytes(StandardCharsets.UTF_8)), "AES");
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Could not prepare the token key", ex);
        }
    }
}
