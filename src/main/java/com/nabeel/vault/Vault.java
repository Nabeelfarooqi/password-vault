package com.nabeel.vault;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import javax.crypto.SecretKey;

/** An encrypted vault. Entries are readable only between {@link #unlock} and {@link #lock}. */
final class Vault {

    static final String HEADER_ID = "__vault__";
    static final int MIN_MASTER_LENGTH = 12;

    private final VaultStore store;
    private final Consumer<List<VaultStore.LegacyItem>> legacyBackup;
    private final List<Credential> entries = new ArrayList<>();
    private SecretKey key;

    Vault(VaultStore store) {
        this(store, items -> { });
    }

    /** @param legacyBackup receives the untouched version 1 records before they are upgraded */
    Vault(VaultStore store, Consumer<List<VaultStore.LegacyItem>> legacyBackup) {
        this.store = store;
        this.legacyBackup = legacyBackup;
    }

    String storeLabel() {
        return store.label();
    }

    synchronized boolean exists() {
        return store.get(HEADER_ID).isPresent() || store.legacyCheck().isPresent();
    }

    synchronized boolean isUnlocked() {
        return key != null;
    }

    synchronized void create(String masterPassword) {
        if (exists()) {
            throw new VaultException("A vault already exists here");
        }
        requireStrong(masterPassword);
        SecretKey newKey = VaultCrypto.newVaultKey();
        store.put(new VaultStore.Item(HEADER_ID, VaultCrypto.wrapVaultKey(newKey, masterPassword)));
        entries.clear();
        key = newKey;
    }

    synchronized void unlock(String masterPassword) throws WrongPasswordException {
        Optional<String> header = store.get(HEADER_ID);
        SecretKey opened;
        if (header.isPresent()) {
            opened = VaultCrypto.unwrapVaultKey(header.get(), masterPassword);
        } else {
            String check = store.legacyCheck().orElseThrow(() -> new VaultException("No vault found"));
            VaultCrypto.decryptLegacy(check, masterPassword);
            opened = VaultCrypto.newVaultKey();
        }

        List<Credential> loaded = new ArrayList<>();
        for (VaultStore.Item item : store.list()) {
            loaded.add(deserialize(item.id(), VaultCrypto.decryptEntry(opened, item.id(), item.data())));
        }
        if (store.legacyCheck().isPresent()) {
            upgrade(opened, header.isPresent(), masterPassword, loaded);
        }
        entries.clear();
        entries.addAll(loaded);
        key = opened;
    }

    synchronized void lock() {
        key = null;
        entries.clear();
    }

    synchronized List<Credential> entries() {
        requireUnlocked();
        return entries.stream()
                .sorted(Comparator.comparing((Credential c) -> c.site().toLowerCase())
                        .thenComparing(c -> c.username().toLowerCase()))
                .toList();
    }

    synchronized Optional<Credential> find(String id) {
        requireUnlocked();
        return entries.stream().filter(c -> c.id().equals(id)).findFirst();
    }

    /** Adds a login, or replaces the password if this site and username are already saved. */
    synchronized Credential save(String site, String username, String password) {
        requireUnlocked();
        String cleanSite = SiteMatcher.normalize(site);
        String cleanUser = username == null ? "" : username.trim();
        if (cleanSite.isEmpty() || cleanUser.isEmpty() || password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Site, username and password are all required.");
        }
        String id = entries.stream().filter(c -> sameLogin(c, cleanSite, cleanUser)).map(Credential::id)
                .findFirst().orElseGet(() -> UUID.randomUUID().toString());
        Credential credential = new Credential(id, cleanSite, cleanUser, password);
        store.put(new VaultStore.Item(id, VaultCrypto.encryptEntry(key, id, serialize(credential))));
        entries.removeIf(c -> c.id().equals(id));
        entries.add(credential);
        return credential;
    }

    synchronized void delete(String id) {
        requireUnlocked();
        store.delete(id);
        entries.removeIf(c -> c.id().equals(id));
    }

    synchronized void changeMasterPassword(String current, String replacement) throws WrongPasswordException {
        requireUnlocked();
        requireStrong(replacement);
        String header = store.get(HEADER_ID).orElseThrow(() -> new VaultException("No vault found"));
        SecretKey verified = VaultCrypto.unwrapVaultKey(header, current);
        store.put(new VaultStore.Item(HEADER_ID, VaultCrypto.wrapVaultKey(verified, replacement)));
    }

    /**
     * Rewrites version 1 records in the current format. Each new record is stored before its old one
     * is removed, and the old master check goes last, so an interrupted upgrade resumes next time.
     */
    private void upgrade(SecretKey newKey, boolean headerExists, String masterPassword, List<Credential> loaded)
            throws WrongPasswordException {
        List<VaultStore.LegacyItem> legacy = store.legacyItems();
        List<Credential> converted = new ArrayList<>();
        for (VaultStore.LegacyItem item : legacy) { // decrypt everything before changing anything
            converted.add(new Credential(UUID.randomUUID().toString(), SiteMatcher.normalize(item.site()),
                    item.username(), VaultCrypto.decryptLegacy(item.data(), masterPassword)));
        }
        legacyBackup.accept(legacy);
        if (!headerExists) {
            store.put(new VaultStore.Item(HEADER_ID, VaultCrypto.wrapVaultKey(newKey, masterPassword)));
        }
        for (int i = 0; i < legacy.size(); i++) {
            Credential c = converted.get(i);
            boolean alreadyMoved = loaded.stream().anyMatch(e ->
                    sameLogin(e, c.site(), c.username()) && e.password().equals(c.password()));
            if (!alreadyMoved) {
                store.put(new VaultStore.Item(c.id(), VaultCrypto.encryptEntry(newKey, c.id(), serialize(c))));
                loaded.add(c);
            }
            store.delete(legacy.get(i).id());
        }
        store.deleteLegacyCheck();
    }

    private static boolean sameLogin(Credential c, String site, String username) {
        return c.site().equals(site) && c.username().equalsIgnoreCase(username);
    }

    static void requireStrong(String masterPassword) {
        if (masterPassword == null || masterPassword.length() < MIN_MASTER_LENGTH) {
            throw new IllegalArgumentException("Use at least " + MIN_MASTER_LENGTH + " characters.");
        }
    }

    private void requireUnlocked() {
        if (key == null) {
            throw new VaultException("Vault is locked");
        }
    }

    private static byte[] serialize(Credential c) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(c.site());
            out.writeUTF(c.username());
            out.writeUTF(c.password());
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new VaultException("Entry is too long to save", e);
        }
    }

    private static Credential deserialize(String id, byte[] plain) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(plain));
            return new Credential(id, in.readUTF(), in.readUTF(), in.readUTF());
        } catch (IOException e) {
            throw new VaultException("Unreadable entry", e);
        }
    }
}
