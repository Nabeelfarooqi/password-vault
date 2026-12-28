package com.nabeel.vault;

/** One decrypted login. Exists only in memory while the vault is unlocked. */
record Credential(String id, String site, String username, String password) {
    @Override
    public String toString() {
        return "Credential[" + id + "]"; // never print secrets in logs
    }
}
