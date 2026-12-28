package com.nabeel.vault;

import java.nio.file.Files;

/** Runs the real local API with made-up logins, for the browser test in browser-extension/test. */
final class BrowserTestServer {
    public static void main(String[] args) throws Exception {
        Vault vault = new Vault(new MemoryStore());
        vault.create("browser test only");
        vault.save("localhost", "nabeel", "saved-login-secret");
        vault.save("github.com", "nabeel", "github-secret");
        Pairing pairing = new Pairing(Files.createTempDirectory("vault-test").resolve("pairing"));
        String code = pairing.newCode();
        new LocalApiServer(vault, pairing, () -> { }).start(LocalApiServer.DEFAULT_PORT);
        System.out.println("CODE " + code);
        while (System.in.read() >= 0) { // each line locks the vault; closing the input ends the process
            vault.lock();
            System.out.println("LOCKED");
        }
        System.exit(0);
    }

    private BrowserTestServer() {
    }
}
