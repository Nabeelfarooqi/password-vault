package com.nabeel.vault;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

/**
 * Stores records in one DynamoDB table with a string partition key named "id".
 *
 * <p>Needs only GetItem, PutItem, DeleteItem and Scan on that table.
 */
final class DynamoDbVaultStore implements VaultStore {

    private static final String LEGACY_CHECK_ID = "__master_check__";
    private static final String DATA = "data";
    private static final String LEGACY_DATA = "encryptedPassword";

    private final DynamoDbClient client;
    private final String table;

    DynamoDbVaultStore(String region, String table) {
        this.client = DynamoDbClient.builder().region(Region.of(region)).build();
        this.table = table;
    }

    @Override
    public String label() {
        return "AWS DynamoDB";
    }

    @Override
    public Optional<String> get(String id) {
        return attribute(id, DATA);
    }

    @Override
    public void put(Item item) {
        call(() -> client.putItem(r -> r.tableName(table)
                .item(Map.of("id", text(item.id()), DATA, text(item.data())))));
    }

    @Override
    public void delete(String id) {
        call(() -> client.deleteItem(r -> r.tableName(table).key(Map.of("id", text(id)))));
    }

    @Override
    public List<Item> list() {
        return scan().stream()
                .filter(row -> row.containsKey(DATA) && !row.get("id").s().equals(Vault.HEADER_ID))
                .map(row -> new Item(row.get("id").s(), row.get(DATA).s()))
                .toList();
    }

    @Override
    public List<LegacyItem> legacyItems() {
        return scan().stream()
                .filter(row -> row.containsKey(LEGACY_DATA) && !row.get("id").s().equals(LEGACY_CHECK_ID))
                .map(row -> new LegacyItem(row.get("id").s(), row.get("site").s(), row.get("username").s(),
                        row.get(LEGACY_DATA).s()))
                .toList();
    }

    @Override
    public Optional<String> legacyCheck() {
        return attribute(LEGACY_CHECK_ID, LEGACY_DATA);
    }

    @Override
    public void deleteLegacyCheck() {
        delete(LEGACY_CHECK_ID);
    }

    private Optional<String> attribute(String id, String name) {
        Map<String, AttributeValue> row = call(() ->
                client.getItem(r -> r.tableName(table).key(Map.of("id", text(id))).consistentRead(true)).item());
        return Optional.ofNullable(row.get(name)).map(AttributeValue::s);
    }

    private List<Map<String, AttributeValue>> scan() {
        // DynamoDB returns at most 1 MB per request, so follow every page.
        return call(() -> {
            List<Map<String, AttributeValue>> rows = new ArrayList<>();
            client.scanPaginator(r -> r.tableName(table).consistentRead(true)).items().forEach(rows::add);
            return rows;
        });
    }

    private static AttributeValue text(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private static <T> T call(java.util.function.Supplier<T> request) {
        try {
            return request.get();
        } catch (SdkException e) {
            throw new VaultException("Can't reach AWS. Check your internet connection and AWS credentials.", e);
        }
    }
}
