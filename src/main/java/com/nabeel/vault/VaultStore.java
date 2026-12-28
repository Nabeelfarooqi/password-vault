package com.nabeel.vault;

import java.util.List;
import java.util.Optional;

/** Where encrypted records live. Implementations never see a password, site name or username. */
interface VaultStore {

    /** An opaque record: a random id and its ciphertext. */
    record Item(String id, String data) {
    }

    /** An entry written by version 1, which left the site and username readable. */
    record LegacyItem(String id, String site, String username, String data) {
    }

    /** Short name shown in the app, such as "This computer". */
    String label();

    Optional<String> get(String id);

    void put(Item item);

    void delete(String id);

    /** Every current-format record except the vault header. */
    List<Item> list();

    default List<LegacyItem> legacyItems() {
        return List.of();
    }

    /** The version 1 master password check, if this storage still has one. */
    default Optional<String> legacyCheck() {
        return Optional.empty();
    }

    default void deleteLegacyCheck() {
    }
}
