package com.nabeel.vault;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class LocalApiServerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final HttpClient client = HttpClient.newHttpClient();
    private Vault vault;
    private Pairing pairing;
    private LocalApiServer server;
    private String code;
    private Credential github;

    @Before
    public void start() throws IOException {
        vault = new Vault(new MemoryStore());
        vault.create("correct horse battery");
        github = vault.save("github.com", "nabeel", "gh-\"secret\"\n");
        vault.save("bank.example", "nabeel", "bank-secret");
        pairing = new Pairing(folder.getRoot().toPath().resolve("pairing"));
        code = pairing.newCode();
        server = new LocalApiServer(vault, pairing, () -> { });
        server.start(0);
    }

    @After
    public void stop() {
        server.stop();
    }

    @Test
    public void websiteCannotReadPasswords() throws Exception {
        // Version 1 answered this request from any website with every matching password.
        HttpResponse<String> reply = send(request("/logins", "page=https://github.com")
                .header("Origin", "https://evil.example"));
        assertEquals(403, reply.statusCode());
        assertFalse(reply.body().contains("nabeel"));
        assertTrue(reply.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
    }

    @Test
    public void websiteIsRefusedEvenWithTheCode() throws Exception {
        assertEquals(403, send(paired("/logins", "page=https://github.com")
                .header("Origin", "https://evil.example")).statusCode());
        assertEquals(403, send(paired("/logins", "page=https://github.com")
                .header("Origin", "null")).statusCode());
    }

    @Test
    public void preflightGetsNoPermission() throws Exception {
        HttpResponse<String> reply = send(HttpRequest.newBuilder(uri("/fill"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "https://evil.example"));
        assertEquals(403, reply.statusCode());
        assertTrue(reply.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
    }

    @Test
    public void missingOrWrongCodeIsRefused() throws Exception {
        assertEquals(401, send(request("/logins", "page=https://github.com")).statusCode());
        assertEquals(401, send(request("/logins", "page=https://github.com")
                .header("Authorization", "Bearer guess")).statusCode());
    }

    @Test
    public void newCodeDisconnectsTheOldBrowser() throws Exception {
        pairing.newCode();
        assertEquals(401, send(paired("/logins", "page=https://github.com")).statusCode());
    }

    @Test
    public void dnsRebindingIsRefused() throws Exception {
        try (Socket socket = new Socket("127.0.0.1", server.port())) {
            socket.getOutputStream().write(("GET /status HTTP/1.1\r\nHost: evil.example:" + server.port()
                    + "\r\nAuthorization: Bearer " + code + "\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            String reply = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(reply, reply.startsWith("HTTP/1.1 403"));
        }
    }

    @Test
    public void listingShowsUsernamesForThisSiteOnly() throws Exception {
        String body = send(paired("/logins", "page=https://gist.github.com/new")).body();
        assertTrue(body, body.contains("nabeel"));
        assertFalse(body, body.contains("secret"));
        assertFalse(body, body.contains("bank"));
        assertEquals("[]", send(paired("/logins", "page=https://github.com.evil.example")).body());
    }

    @Test
    public void passwordIsReleasedOnlyToItsOwnSite() throws Exception {
        String form = "id=" + github.id() + "&page=";
        HttpResponse<String> right = send(paired("/fill", form + "https://github.com/login"));
        assertEquals("{\"username\":\"nabeel\",\"password\":\"gh-\\\"secret\\\"\\n\"}", right.body());
        assertEquals("no-store", right.headers().firstValue("Cache-Control").orElse(""));
        assertEquals(404, send(paired("/fill", form + "https://evil.example")).statusCode());
        assertEquals("plain HTTP", 404, send(paired("/fill", form + "http://github.com")).statusCode());
    }

    @Test
    public void lockedVaultReleasesNothing() throws Exception {
        vault.lock();
        assertEquals(423, send(paired("/logins", "page=https://github.com")).statusCode());
        assertEquals(423, send(paired("/fill", "id=" + github.id() + "&page=https://github.com")).statusCode());
    }

    @Test
    public void savingUsesThePageDomain() throws Exception {
        String password = URLEncoder.encode("p&ss=w rd+%", StandardCharsets.UTF_8);
        assertEquals(200, send(paired("/save",
                "page=https://new.example/signup&username=me&password=" + password)).statusCode());
        assertEquals("p&ss=w rd+%", vault.entries().stream().filter(c -> c.site().equals("new.example"))
                .findFirst().orElseThrow().password());
        assertEquals(400, send(paired("/save", "page=https://new.example&username=&password=x")).statusCode());
    }

    @Test
    public void oversizedRequestIsRefused() throws Exception {
        assertEquals(413, send(paired("/save", "page=" + "a".repeat(20_000))).statusCode());
    }

    @Test
    public void unknownPathIsNotAnAlias() throws Exception {
        assertEquals(404, send(paired("/logins/extra", "page=https://github.com")).statusCode());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.port() + path);
    }

    private HttpRequest.Builder request(String path, String form) {
        return HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.ofString(form));
    }

    private HttpRequest.Builder paired(String path, String form) {
        return request(path, form).header("Authorization", "Bearer " + code);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
