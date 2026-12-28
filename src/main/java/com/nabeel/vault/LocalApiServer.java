package com.nabeel.vault;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * The only way into the vault from outside the app, used by the browser extension.
 *
 * <p>Every website can send requests to 127.0.0.1, so the address alone protects nothing. Each
 * request must name this exact host, must not come from a web page, and must carry the pairing code.
 * The server sends no CORS headers, so a page could not read a reply even if one were sent.
 */
final class LocalApiServer {

    static final int DEFAULT_PORT = 17431;
    private static final int MAX_BODY_BYTES = 16 * 1024;

    private final Vault vault;
    private final Pairing pairing;
    private final Runnable onActivity;
    private HttpServer server;
    private ExecutorService executor;

    LocalApiServer(Vault vault, Pairing pairing, Runnable onActivity) {
        this.vault = vault;
        this.pairing = pairing;
        this.onActivity = onActivity;
    }

    void start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
        route("/status", "GET", (exchange, form) -> Reply.ok("{\"unlocked\":" + vault.isUnlocked() + "}"));
        route("/logins", "POST", this::logins);
        route("/fill", "POST", this::fill);
        route("/save", "POST", this::save);
        executor = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "vault-api");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    void stop() {
        if (server != null) {
            server.stop(0);
            executor.shutdownNow();
        }
    }

    /** Lists matching usernames. Passwords are never included. */
    private Reply logins(HttpExchange exchange, Map<String, String> form) {
        String page = form.getOrDefault("page", "");
        List<Credential> matches = vault.entries().stream()
                .filter(c -> SiteMatcher.matches(c.site(), page)).toList();
        return Reply.ok(matches.stream()
                .map(c -> Json.object("id", c.id(), "site", c.site(), "username", c.username()))
                .collect(Collectors.joining(",", "[", "]")));
    }

    /** Returns one password, after checking again that it belongs to the page. */
    private Reply fill(HttpExchange exchange, Map<String, String> form) {
        Optional<Credential> match = vault.find(form.getOrDefault("id", ""))
                .filter(c -> SiteMatcher.matches(c.site(), form.getOrDefault("page", "")));
        if (match.isEmpty()) {
            return Reply.error(404, "no_match");
        }
        onActivity.run();
        return Reply.ok(Json.object("username", match.get().username(), "password", match.get().password()));
    }

    /** Saves a login under the page's own domain, whatever the page claims its name is. */
    private Reply save(HttpExchange exchange, Map<String, String> form) {
        String host = SiteMatcher.secureHost(form.getOrDefault("page", ""));
        if (host.isEmpty()) {
            return Reply.error(400, "insecure_page");
        }
        try {
            vault.save(host, form.get("username"), form.get("password"));
        } catch (IllegalArgumentException e) {
            return Reply.error(400, "missing_fields");
        }
        onActivity.run();
        return Reply.ok("{\"saved\":true}");
    }

    private void route(String path, String method, Handler handler) {
        server.createContext(path, exchange -> {
            Reply reply;
            try {
                reply = check(exchange, path, method);
                if (reply == null) {
                    reply = handler.handle(exchange, readForm(exchange));
                }
            } catch (BodyTooLargeException e) {
                reply = Reply.error(413, "too_large");
            } catch (RuntimeException e) {
                reply = Reply.error(500, "failed"); // details stay out of the reply
            }
            send(exchange, reply);
        });
    }

    /** Returns a refusal, or null when the request may continue. */
    private Reply check(HttpExchange exchange, String path, String method) {
        String host = exchange.getRequestHeaders().getFirst("Host");
        if (!("127.0.0.1:" + port()).equals(host)) {
            return Reply.error(403, "wrong_host"); // a DNS rebinding page arrives with its own name
        }
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        if (origin != null && !origin.startsWith("chrome-extension://")) {
            return Reply.error(403, "web_page");
        }
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        String code = authorization != null && authorization.startsWith("Bearer ")
                ? authorization.substring("Bearer ".length()) : null;
        if (!pairing.accepts(code)) {
            return Reply.error(401, "not_paired");
        }
        if (!exchange.getRequestURI().getPath().equals(path)) {
            return Reply.error(404, "not_found");
        }
        if (!method.equals(exchange.getRequestMethod())) {
            return Reply.error(405, "wrong_method");
        }
        if (!path.equals("/status") && !vault.isUnlocked()) {
            return Reply.error(423, "locked");
        }
        return null;
    }

    private static Map<String, String> readForm(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw new BodyTooLargeException();
        }
        Map<String, String> form = new HashMap<>();
        for (String pair : new String(body, StandardCharsets.UTF_8).split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) {
                form.put(decode(parts[0]), decode(parts[1]));
            }
        }
        return form;
    }

    private static String decode(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }

    private static void send(HttpExchange exchange, Reply reply) throws IOException {
        try (exchange) {
            byte[] bytes = reply.json().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private interface Handler {
        Reply handle(HttpExchange exchange, Map<String, String> form);
    }

    private record Reply(int status, String json) {
        static Reply ok(String json) {
            return new Reply(200, json);
        }

        static Reply error(int status, String code) {
            return new Reply(status, Json.object("error", code));
        }
    }

    private static final class BodyTooLargeException extends RuntimeException {
    }
}
