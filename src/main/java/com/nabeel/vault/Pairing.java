package com.nabeel.vault;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * The secret shared by the desktop app and one browser extension.
 *
 * <p>The code is shown once. Only its SHA-256 hash is saved, which is enough because the code is
 * 256 random bits and can't be guessed from the hash.
 */
final class Pairing {

    private final Path file;
    private volatile String savedHash;

    Pairing(Path file) {
        this.file = file;
        this.savedHash = PrivateFiles.read(file).trim();
    }

    boolean isPaired() {
        return !savedHash.isEmpty();
    }

    /** Creates a new code and disconnects whichever browser used the previous one. */
    String newCode() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String hash = hash(code);
        PrivateFiles.write(file, hash);
        savedHash = hash;
        return code;
    }

    boolean accepts(String code) {
        return isPaired() && code != null && MessageDigest.isEqual(
                hash(code).getBytes(StandardCharsets.US_ASCII), savedHash.getBytes(StandardCharsets.US_ASCII));
    }

    private static String hash(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
