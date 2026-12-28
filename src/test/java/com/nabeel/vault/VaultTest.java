package com.nabeel.vault;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class VaultTest {
    private static final String MASTER = "correct horse battery";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private MemoryStore store;
    private Vault vault;

    @Before
    public void createVault() {
        store = new MemoryStore();
        vault = new Vault(store);
        vault.create(MASTER);
    }

    @Test
    public void savedLoginSurvivesLockAndUnlock() throws Exception {
        vault.save("https://github.com/login", "nabeel", "s3cret-pässword");
        vault.lock();
        assertThrows(VaultException.class, vault::entries);

        Vault reopened = new Vault(store);
        reopened.unlock(MASTER);
        Credential saved = reopened.entries().get(0);
        assertEquals("github.com", saved.site());
        assertEquals("nabeel", saved.username());
        assertEquals("s3cret-pässword", saved.password());
    }

    @Test
    public void wrongMasterPasswordIsRejected() {
        vault.lock();
        assertThrows(WrongPasswordException.class, () -> vault.unlock("correct horse batterz"));
        assertFalse(vault.isUnlocked());
    }

    @Test
    public void storageSeesNoSiteUsernameOrPassword() {
        vault.save("mybank.example", "nabeel@example.com", "hunter2hunter2");
        String everythingStored = store.items.toString();
        for (String secret : List.of("mybank", "nabeel", "hunter2")) {
            assertFalse(secret + " is readable in storage", everythingStored.contains(secret));
        }
    }

    @Test
    public void changedEntryIsDetected() {
        Credential saved = vault.save("a.example", "me", "one");
        String data = store.items.get(saved.id());
        char last = data.charAt(10) == 'A' ? 'B' : 'A';
        store.items.put(saved.id(), data.substring(0, 10) + last + data.substring(11));
        assertThrows(VaultException.class, () -> new Vault(store).unlock(MASTER));
    }

    @Test
    public void swappingTwoEntriesIsDetected() {
        Credential first = vault.save("a.example", "me", "one");
        Credential second = vault.save("b.example", "me", "two");
        String firstData = store.items.get(first.id());
        store.items.put(first.id(), store.items.get(second.id()));
        store.items.put(second.id(), firstData);
        assertThrows(VaultException.class, () -> new Vault(store).unlock(MASTER));
    }

    @Test
    public void savingTheSameLoginTwiceUpdatesIt() {
        vault.save("a.example", "me", "old");
        vault.save("https://www.a.example/", "ME", "new");
        assertEquals(1, vault.entries().size());
        assertEquals("new", vault.entries().get(0).password());
        assertEquals("header and one entry", 2, store.items.size());
    }

    @Test
    public void changingMasterPasswordKeepsEntries() throws Exception {
        vault.save("a.example", "me", "one");
        assertThrows(WrongPasswordException.class,
                () -> vault.changeMasterPassword("not the password", "another long phrase"));
        vault.changeMasterPassword(MASTER, "another long phrase");

        Vault reopened = new Vault(store);
        assertThrows(WrongPasswordException.class, () -> reopened.unlock(MASTER));
        reopened.unlock("another long phrase");
        assertEquals("one", reopened.entries().get(0).password());
    }

    @Test
    public void shortMasterPasswordIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Vault(new MemoryStore()).create("short"));
    }

    @Test
    public void versionOneVaultIsUpgraded() throws Exception {
        MemoryStore old = versionOneStore();
        List<VaultStore.LegacyItem> backup = new ArrayList<>();
        Vault upgraded = new Vault(old, backup::addAll);
        assertTrue(upgraded.exists());
        assertThrows(WrongPasswordException.class, () -> upgraded.unlock("wrong password"));
        assertEquals("a wrong password changes nothing", 2, old.legacy.size());

        upgraded.unlock("old pw");
        assertEquals(List.of("one", "two"), upgraded.entries().stream().map(Credential::password).toList());
        assertEquals(2, backup.size());
        assertTrue(old.legacy.isEmpty());
        assertTrue(old.legacyCheck().isEmpty());

        Vault reopened = new Vault(old);
        reopened.unlock("old pw");
        assertEquals(2, reopened.entries().size());
    }

    @Test
    public void interruptedUpgradeResumesWithoutLosingOrRepeatingLogins() throws Exception {
        MemoryStore old = versionOneStore();
        old.writesBeforeFailure = 2; // the header and the first entry succeed, then the network drops
        assertThrows(VaultException.class, () -> new Vault(old).unlock("old pw"));
        assertEquals(1, old.legacy.size());

        old.writesBeforeFailure = Integer.MAX_VALUE;
        Vault resumed = new Vault(old);
        resumed.unlock("old pw");
        assertEquals(List.of("one", "two"), resumed.entries().stream().map(Credential::password).toList());
        assertTrue(old.legacy.isEmpty());
    }

    @Test
    public void localFileKeepsTheVaultPrivate() throws Exception {
        Path file = folder.getRoot().toPath().resolve("vault/vault.txt");
        Vault local = new Vault(new LocalFileVaultStore(file));
        local.create(MASTER);
        Credential saved = local.save("a.example", "me", "one");
        local.save("b.example", "me", "two");
        local.delete(saved.id());

        Vault reopened = new Vault(new LocalFileVaultStore(file));
        reopened.unlock(MASTER);
        assertEquals(1, reopened.entries().size());
        assertFalse(Files.readString(file).contains("b.example"));
        if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
            assertEquals("only the owner may read it", 2, Files.getPosixFilePermissions(file).size());
        }
    }

    @Test
    public void encryptingTwiceNeverRepeats() {
        var key = VaultCrypto.newVaultKey();
        assertNotEquals(VaultCrypto.encryptEntry(key, "id", new byte[8]),
                VaultCrypto.encryptEntry(key, "id", new byte[8]));
    }

    private static MemoryStore versionOneStore() throws Exception {
        MemoryStore old = new MemoryStore();
        old.legacyCheck = LegacyFormat.encrypt("verified", "old pw");
        old.legacy.put("netflix|me", new VaultStore.LegacyItem("netflix|me", "netflix", "me",
                LegacyFormat.encrypt("one", "old pw")));
        old.legacy.put("steam|me", new VaultStore.LegacyItem("steam|me", "steam", "me",
                LegacyFormat.encrypt("two", "old pw")));
        return old;
    }
}
