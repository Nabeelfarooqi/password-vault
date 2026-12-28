package com.nabeel.vault;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class PasswordGeneratorTest {
    @Test
    public void everyPasswordHasAllFourCharacterTypes() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2_000; i++) {
            String password = PasswordGenerator.generate(PasswordGenerator.DEFAULT_LENGTH);
            assertEquals(20, password.length());
            assertTrue(password, password.matches("(?=.*[A-Z])(?=.*[a-z])(?=.*\\d)(?=.*[!@#$()]).*"));
            assertTrue("repeated password", seen.add(password));
        }
    }

    @Test
    public void tooShortIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> PasswordGenerator.generate(3));
    }
}
