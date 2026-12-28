package com.nabeel.vault;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * All cryptography in the app.
 *
 * <p>A random 256-bit vault key encrypts every entry. The master password never encrypts entries
 * directly: PBKDF2 turns it into a second key, which only wraps the vault key. Unlocking therefore
 * runs the slow PBKDF2 step once instead of once per entry, and changing the master password
 * rewrites one record.
 */
final class VaultCrypto {

    /** OWASP's recommended minimum for PBKDF2-HMAC-SHA256. */
    static final int ITERATIONS = 600_000;

    private static final String VERSION = "v2";
    private static final int MIN_ITERATIONS = 100_000;
    private static final int MAX_ITERATIONS = 10_000_000;
    private static final int LEGACY_ITERATIONS = 65_536;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int KEY_BITS = 256;
    private static final int TAG_BITS = 128;
    private static final byte[] KEY_CONTEXT = "vault-key".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RANDOM = new SecureRandom();

    private VaultCrypto() {
    }

    static SecretKey newVaultKey() {
        return new SecretKeySpec(randomBytes(KEY_BITS / 8), "AES");
    }

    /** Encrypts the vault key with the master password. Format: v2:iterations:salt:ciphertext. */
    static String wrapVaultKey(SecretKey vaultKey, String masterPassword) {
        byte[] salt = randomBytes(SALT_BYTES);
        SecretKey wrappingKey = deriveKey(masterPassword, salt, ITERATIONS);
        return String.join(":", VERSION, Integer.toString(ITERATIONS), encode(salt),
                encode(seal(wrappingKey, vaultKey.getEncoded(), KEY_CONTEXT)));
    }

    static SecretKey unwrapVaultKey(String header, String masterPassword) throws WrongPasswordException {
        String[] parts = header.split(":");
        if (parts.length != 4 || !VERSION.equals(parts[0])) {
            throw new VaultException("Unsupported vault format");
        }
        int iterations = Integer.parseInt(parts[1]);
        if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS) {
            throw new VaultException("Vault header has an unsafe iteration count");
        }
        SecretKey wrappingKey = deriveKey(masterPassword, decode(parts[2]), iterations);
        try {
            return new SecretKeySpec(open(wrappingKey, decode(parts[3]), KEY_CONTEXT), "AES");
        } catch (AEADBadTagException e) {
            throw new WrongPasswordException();
        }
    }

    /**
     * Encrypts one entry. The record id is authenticated with the ciphertext, so whoever controls
     * the storage cannot swap one site's password into another site's record without detection.
     */
    static String encryptEntry(SecretKey vaultKey, String id, byte[] plaintext) {
        return VERSION + ":" + encode(seal(vaultKey, plaintext, entryContext(id)));
    }

    static byte[] decryptEntry(SecretKey vaultKey, String id, String data) {
        if (!data.startsWith(VERSION + ":")) {
            throw new VaultException("Unsupported entry format");
        }
        try {
            return open(vaultKey, decode(data.substring(VERSION.length() + 1)), entryContext(id));
        } catch (AEADBadTagException e) {
            throw new VaultException("A saved entry was changed or moved outside this app", e);
        }
    }

    /** Reads version 1 data (salt, IV and ciphertext in one blob) so old vaults can be upgraded. */
    static String decryptLegacy(String data, String masterPassword) throws WrongPasswordException {
        byte[] blob = decode(data);
        if (blob.length <= SALT_BYTES + IV_BYTES) {
            throw new VaultException("Unreadable version 1 entry");
        }
        SecretKey key = deriveKey(masterPassword, Arrays.copyOf(blob, SALT_BYTES), LEGACY_ITERATIONS);
        try {
            byte[] plain = open(key, Arrays.copyOfRange(blob, SALT_BYTES, blob.length), new byte[0]);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new WrongPasswordException();
        }
    }

    private static byte[] entryContext(String id) {
        return ("entry:" + id).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] seal(SecretKey key, byte[] plaintext, byte[] context) {
        try {
            byte[] iv = randomBytes(IV_BYTES);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(context);
            byte[] sealed = cipher.doFinal(plaintext);
            return ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array();
        } catch (GeneralSecurityException e) {
            throw new VaultException("Encryption failed", e);
        }
    }

    private static byte[] open(SecretKey key, byte[] blob, byte[] context) throws AEADBadTagException {
        if (blob.length < IV_BYTES + TAG_BITS / 8) {
            throw new VaultException("Encrypted data is too short");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES));
            cipher.updateAAD(context);
            return cipher.doFinal(blob, IV_BYTES, blob.length - IV_BYTES);
        } catch (AEADBadTagException e) {
            throw e;
        } catch (GeneralSecurityException e) {
            throw new VaultException("Decryption failed", e);
        }
    }

    static SecretKey deriveKey(String password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
        } catch (GeneralSecurityException e) {
            throw new VaultException("Key derivation failed", e);
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static String encode(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static byte[] decode(String text) {
        try {
            return Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            throw new VaultException("Saved data is not readable", e);
        }
    }
}
