package com.nabeel.vault;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/** Settings, read from environment variables with working defaults. */
record AppConfig(Path folder, boolean useAws, String region, String table) {

    static AppConfig load() {
        String home = System.getProperty("user.home");
        String folder = setting("VAULT_HOME", Path.of(home, ".password-vault").toString());
        boolean hasAws = System.getenv("AWS_ACCESS_KEY_ID") != null
                || Files.exists(Path.of(home, ".aws", "credentials"));
        String store = setting("VAULT_STORE", hasAws ? "aws" : "local");
        if (!store.equals("aws") && !store.equals("local")) {
            throw new IllegalArgumentException("VAULT_STORE must be \"aws\" or \"local\"");
        }
        return new AppConfig(Path.of(folder), store.equals("aws"),
                setting("VAULT_AWS_REGION", "us-east-2"), setting("VAULT_AWS_TABLE", "PasswordVault"));
    }

    Vault openVault() {
        VaultStore store = useAws ? new DynamoDbVaultStore(region, table)
                : new LocalFileVaultStore(folder.resolve("vault.txt"));
        return new Vault(store, this::backUp);
    }

    Pairing openPairing() {
        return new Pairing(folder.resolve("browser-pairing"));
    }

    /** Keeps the version 1 records, still encrypted, in case an upgrade ever needs to be undone. */
    private void backUp(List<VaultStore.LegacyItem> items) {
        if (items.isEmpty()) {
            return;
        }
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        PrivateFiles.write(folder.resolve("backup-v1-" + stamp + ".txt"), items.stream()
                .map(i -> String.join("\t", i.id(), i.site(), i.username(), i.data()) + "\n")
                .collect(Collectors.joining()));
    }

    private static String setting(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
