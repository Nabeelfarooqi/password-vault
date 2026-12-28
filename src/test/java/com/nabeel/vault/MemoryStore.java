package com.nabeel.vault;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Stands in for DynamoDB, including version 1 records, and can fail partway through. */
final class MemoryStore implements VaultStore {
    final Map<String, String> items = new LinkedHashMap<>();
    final Map<String, LegacyItem> legacy = new LinkedHashMap<>();
    String legacyCheck;
    int writesBeforeFailure = Integer.MAX_VALUE;

    @Override
    public String label() {
        return "Memory";
    }

    @Override
    public Optional<String> get(String id) {
        return Optional.ofNullable(items.get(id));
    }

    @Override
    public void put(Item item) {
        if (writesBeforeFailure-- <= 0) {
            throw new VaultException("connection lost");
        }
        items.put(item.id(), item.data());
    }

    @Override
    public void delete(String id) {
        items.remove(id);
        legacy.remove(id);
    }

    @Override
    public List<Item> list() {
        List<Item> result = new ArrayList<>();
        items.forEach((id, data) -> {
            if (!id.equals(Vault.HEADER_ID)) {
                result.add(new Item(id, data));
            }
        });
        return result;
    }

    @Override
    public List<LegacyItem> legacyItems() {
        return List.copyOf(legacy.values());
    }

    @Override
    public Optional<String> legacyCheck() {
        return Optional.ofNullable(legacyCheck);
    }

    @Override
    public void deleteLegacyCheck() {
        legacyCheck = null;
    }
}
