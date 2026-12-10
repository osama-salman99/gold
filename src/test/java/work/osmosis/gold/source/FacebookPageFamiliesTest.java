package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Facebook blocks a server's IPv6 and IPv4 addresses separately. Two local servers stand in for it on one made-up
 * host, one per connection type, and either can be made to send Gold to the login page.
 */
class FacebookPageFamiliesTest {
    private static final String LOGIN = "https://www.facebook.com/login/?next=https%3A%2F%2Fwww.facebook.com%2Fjjsjo";

    private HttpServer v6;
    private HttpServer v4;
    private final AtomicInteger v6Hits = new AtomicInteger();
    private final AtomicInteger v4Hits = new AtomicInteger();
    private volatile boolean v6Blocked;
    private volatile boolean v4Blocked;
    private FacebookPage facebook;

    @BeforeEach
    void start() throws IOException {
        v6 = server(InetAddress.getByName("::1"), 0, v6Hits, () -> v6Blocked);
        int port = v6.getAddress().getPort();
        v4 = server(InetAddress.getByName("127.0.0.1"), port, v4Hits, () -> v4Blocked);
        facebook = new FacebookPage("http://fb.test:" + port + "/jjsjo/", "test",
                List.of("--resolve", "fb.test:" + port + ":[::1],127.0.0.1"));
    }

    @AfterEach
    void stop() {
        v6.stop(0);
        v4.stop(0);
    }

    @Test
    void readsOverIPv4WhenIPv6IsSentToTheLogin() throws Exception {
        v6Blocked = true;
        assertEquals(List.of(), facebook.latest(id -> true));
        assertEquals(1, v6Hits.get());
        assertEquals(1, v4Hits.get());
    }

    @Test
    void triesTheConnectionThatGotThroughLastFirst() throws Exception {
        v6Blocked = true;
        facebook.latest(id -> true);
        facebook.latest(id -> true);
        assertEquals(1, v6Hits.get());
        assertEquals(2, v4Hits.get());

        // And back again when the block flips.
        v6Blocked = false;
        v4Blocked = true;
        facebook.latest(id -> true);
        facebook.latest(id -> true);
        assertEquals(3, v6Hits.get());
        assertEquals(3, v4Hits.get());
    }

    @Test
    void readsOverIPv6WhileItWorks() throws Exception {
        facebook.latest(id -> true);
        assertEquals(1, v6Hits.get());
        assertEquals(0, v4Hits.get());
    }

    @Test
    void namesBothConnectionsWhenBothAreBlocked() {
        v6Blocked = true;
        v4Blocked = true;
        IOException e = assertThrows(IOException.class, () -> facebook.latest(id -> true));
        String all = e.getMessage() + List.of(e.getSuppressed()).stream().map(Throwable::getMessage).toList();
        assertTrue(all.contains("IPv6: Facebook answered 302 to " + LOGIN), all);
        assertTrue(all.contains("IPv4: Facebook answered 302 to " + LOGIN), all);
    }

    @Test
    void downloadsAPictureAsIs() throws Exception {
        v6Blocked = true;
        byte[] picture = facebook.download("http://fb.test:" + v4.getAddress().getPort() + "/picture.jpg");
        assertEquals(5000, picture.length);
        assertEquals((byte) 0xFF, picture[0]);
    }

    private HttpServer server(InetAddress host, int port, AtomicInteger hits, java.util.function.BooleanSupplier blocked)
            throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(host, port), 0);
        byte[] page = sample("facebook-photos.html");
        byte[] picture = new byte[5000];
        picture[0] = (byte) 0xFF;
        s.createContext("/", ex -> {
            hits.incrementAndGet();
            if (blocked.getAsBoolean()) {
                ex.getResponseHeaders().add("Location", LOGIN);
                ex.sendResponseHeaders(302, -1);
            } else {
                byte[] body = ex.getRequestURI().getPath().endsWith(".jpg") ? picture : page;
                ex.sendResponseHeaders(200, body.length);
                ex.getResponseBody().write(body);
            }
            ex.close();
        });
        s.start();
        return s;
    }

    private byte[] sample(String name) throws IOException {
        try (var in = getClass().getResourceAsStream("/source/" + name)) {
            return in.readAllBytes();
        }
    }
}
