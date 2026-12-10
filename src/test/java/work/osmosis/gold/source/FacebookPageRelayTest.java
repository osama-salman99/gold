package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Facebook may block a server but not Cloudflare, so the pages go through Gold's Worker. A local server stands in for the
 * Worker: it checks the token as the real one does and answers for Facebook from the saved photos tab.
 */
class FacebookPageRelayTest {
    private static final String TOKEN = "test-token";

    private HttpServer relay;
    /** What the relay was asked to fetch, and what reached it directly. */
    private final List<String> relayed = new CopyOnWriteArrayList<>();
    private final List<String> direct = new CopyOnWriteArrayList<>();
    private String relayUrl;
    private List<String> resolve;

    @BeforeEach
    void start() throws IOException {
        relay = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        byte[] page = sample("facebook-photos.html");
        byte[] picture = new byte[5000];
        relay.createContext("/", ex -> {
            String query = ex.getRequestURI().getRawQuery();
            if (query == null) {
                direct.add(ex.getRequestURI().getPath());
                byte[] body = ex.getRequestURI().getPath().endsWith(".jpg") ? picture : page;
                ex.sendResponseHeaders(200, body.length);
                ex.getResponseBody().write(body);
            } else if (!TOKEN.equals(ex.getRequestHeaders().getFirst("X-Relay-Token"))) {
                ex.sendResponseHeaders(403, -1);
            } else {
                relayed.add(URLDecoder.decode(query.substring("u=".length()), StandardCharsets.UTF_8));
                ex.sendResponseHeaders(200, page.length);
                ex.getResponseBody().write(page);
            }
            ex.close();
        });
        relay.start();
        int port = relay.getAddress().getPort();
        relayUrl = "http://relay.test:" + port + "/";
        resolve = List.of("--resolve", "relay.test:" + port + ":127.0.0.1", "--resolve", "pics.test:" + port + ":127.0.0.1");
    }

    @AfterEach
    void stop() {
        relay.stop(0);
    }

    @Test
    void fetchesThePageThroughTheRelayWithItsToken() throws Exception {
        FacebookPage facebook = new FacebookPage("https://www.facebook.com/jjsjo/", "test", resolve, relayUrl, TOKEN);
        assertEquals(List.of(), facebook.latest(id -> true));
        assertEquals(List.of("https://www.facebook.com/jjsjo/photos/"), relayed);
    }

    @Test
    void downloadsPicturesDirectlyNotThroughTheRelay() throws Exception {
        FacebookPage facebook = new FacebookPage("https://www.facebook.com/jjsjo/", "test", resolve, relayUrl, TOKEN);
        int port = relay.getAddress().getPort();
        assertEquals(5000, facebook.download("http://pics.test:" + port + "/picture.jpg").length);
        assertEquals(List.of(), relayed);
        assertEquals(List.of("/picture.jpg"), direct);
    }

    @Test
    void failsWhenTheRelayRefusesTheToken() {
        FacebookPage facebook = new FacebookPage("https://www.facebook.com/jjsjo/", "test", resolve, relayUrl, "wrong");
        IOException e = assertThrows(IOException.class, () -> facebook.latest(id -> true));
        assertTrue(e.getMessage().contains("403"), e.getMessage());
    }

    @Test
    void asksFacebookDirectlyWithoutAToken() throws Exception {
        // No token: the made-up page host is fetched as it is, here pointed at the stand-in, and never relayed.
        int port = relay.getAddress().getPort();
        FacebookPage facebook = new FacebookPage("http://pics.test:" + port + "/jjsjo/", "test", resolve, relayUrl, "");
        facebook.latest(id -> true);
        assertEquals(List.of(), relayed);
        assertEquals(List.of("/jjsjo/photos/"), direct);
    }

    private byte[] sample(String name) throws IOException {
        try (var in = getClass().getResourceAsStream("/source/" + name)) {
            return in.readAllBytes();
        }
    }
}
