package com.nabeel.vault;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Random passwords with at least one uppercase letter, lowercase letter, digit and symbol. */
final class PasswordGenerator {

    static final int DEFAULT_LENGTH = 20;

    private static final List<String> GROUPS = List.of(
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz", "0123456789", "!@#$()");
    private static final String ALL = String.join("", GROUPS);
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordGenerator() {
    }

    static String generate(int length) {
        if (length < GROUPS.size()) {
            throw new IllegalArgumentException("Length must be at least " + GROUPS.size());
        }
        List<Character> characters = new ArrayList<>(length);
        for (String group : GROUPS) {
            characters.add(group.charAt(RANDOM.nextInt(group.length())));
        }
        while (characters.size() < length) {
            characters.add(ALL.charAt(RANDOM.nextInt(ALL.length())));
        }
        // Pass SecureRandom here too: the one-argument shuffle uses a predictable generator.
        Collections.shuffle(characters, RANDOM);
        StringBuilder password = new StringBuilder(length);
        characters.forEach(password::append);
        return password.toString();
    }
}
