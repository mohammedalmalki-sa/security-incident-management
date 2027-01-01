package dev.blue;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

class HttpTest {
    @TempDir Path dir;
    HttpServer server;
    HttpClient client;
    Store store;
    String root;

    @BeforeEach void start() throws Exception {
        store = new Store(dir.resolve("http-test.db"));
        server = App.bind(store, 0);
        server.start();
        root = "http://127.0.0.1:" + server.getAddress().getPort();
        client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    }
    @AfterEach void stop() { if (server != null) server.stop(0); }
    HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(root + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> post(String path, String contentType, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(root + path))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
    String token() throws Exception {
        var response = get("/");
        assertEquals(200, response.statusCode());
        var match = Pattern.compile("name='csrf' value='([0-9a-f]+)'").matcher(response.body());
        assertTrue(match.find(), "page must contain CSRF token");
        return match.group(1);
    }
    static final String FORM = "application/x-www-form-urlencoded";
    @Test void rejectsInvalidRequestsWithoutStateChange() throws Exception {
        String token = token();
        assertEquals(403, post("/create", FORM, "title=Test&severity=LOW&summary=Lab").statusCode());
        assertEquals(415, post("/create", "application/x-www-form-urlencodedevil", "csrf=" + token).statusCode());
        assertEquals(400, post("/create", FORM, "csrf=" + token + "&title=one&title=two&severity=LOW&summary=lab").statusCode());
        assertEquals(413, post("/create", FORM, "csrf=" + token + "&summary=" + "x".repeat(17000)).statusCode());
        assertEquals(0, store.openCount());
    }
    @Test void createsEscapedCaseAndValidatesTransition() throws Exception {
        var page = get("/");
        assertTrue(page.headers().firstValue("Content-Security-Policy").orElse("").contains("frame-ancestors 'none'"));
        assertEquals("no-store", page.headers().firstValue("Cache-Control").orElse(""));
        String token = token();
        var created = post("/create", FORM + "; charset=UTF-8",
                "csrf=" + token + "&title=%3Cscript%3Etest%3C%2Fscript%3E&severity=HIGH&summary=Synthetic");
        assertEquals(303, created.statusCode());
        assertEquals("no-store", created.headers().firstValue("Cache-Control").orElse(""));
        String path = created.headers().firstValue("Location").orElseThrow();
        var detail = get(path);
        assertEquals(200, detail.statusCode());
        assertTrue(detail.body().contains("&lt;script&gt;test&lt;/script&gt;"));
        assertFalse(detail.body().contains("<script>test</script>"));
        String id = path.substring(path.indexOf('=') + 1);
        assertEquals(400, post("/transition", FORM, "csrf=" + token + "&id=" + id + "&status=CONTAINED&rationale=skip").statusCode());
        assertEquals(303, post("/transition", FORM, "csrf=" + token + "&id=" + id + "&status=TRIAGED&rationale=review").statusCode());
        assertEquals(Store.Status.TRIAGED, store.get(Long.parseLong(id)).status());
        assertEquals(2, store.audit(Long.parseLong(id)).size());
    }
}
