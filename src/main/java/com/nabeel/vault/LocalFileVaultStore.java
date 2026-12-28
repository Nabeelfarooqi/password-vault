package com.nabeel.vault;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Stores the same encrypted records in one file, for people who don't want to set up AWS. */
final class LocalFileVaultStore implements VaultStore {

    private final Path file;
    private final Map<String, String> records = new LinkedHashMap<>();

    LocalFileVaultStore(Path file) {
        this.file = file;
        PrivateFiles.read(file).lines().filter(line -> !line.isBlank()).forEach(line -> {
            String[] parts = line.split("\t", 2);
            if (parts.length != 2) {
                throw new VaultException("The vault file is damaged: " + file);
            }
            records.put(parts[0], parts[1]);
        });
    }

    @Override
    public String label() {
        return "This computer";
    }

    @Override
    public synchronized Optional<String> get(String id) {
        return Optional.ofNullable(records.get(id));
    }

    @Override
    public synchronized void put(Item item) {
        Map<String, String> next = new LinkedHashMap<>(records);
        next.put(item.id(), item.data());
        commit(next);
    }

    @Override
    public synchronized void delete(String id) {
        Map<String, String> next = new LinkedHashMap<>(records);
        next.remove(id);
        commit(next);
    }

    @Override
    public synchronized List<Item> list() {
        return records.entrySet().stream().filter(e -> !e.getKey().equals(Vault.HEADER_ID))
                .map(e -> new Item(e.getKey(), e.getValue())).toList();
    }

    /** Memory changes only after the file is safely written, so a full disk can't desync them. */
    private void commit(Map<String, String> next) {
        PrivateFiles.write(file, next.entrySet().stream()
                .map(e -> e.getKey() + "\t" + e.getValue() + "\n").collect(Collectors.joining()));
        records.clear();
        records.putAll(next);
    }
}
