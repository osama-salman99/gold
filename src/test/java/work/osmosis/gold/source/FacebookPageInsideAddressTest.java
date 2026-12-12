package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * The picture's address is read out of Facebook's page, so the running app asks for it only when it is on Facebook's
 * own picture servers: a changed page must not be able to make the server fetch something inside itself.
 */
class FacebookPageInsideAddressTest {

    @Test
    void theRunningAppNeverFetchesAPictureFromInsideTheServer() throws Exception {
        HttpServer inside = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        AtomicInteger asked = new AtomicInteger();
        byte[] body = new byte[5000];
        inside.createContext("/", ex -> {
            asked.incrementAndGet();
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        inside.start();
        try {
            // Built the way Spring builds it for the running app.
            FacebookPage facebook = new FacebookPage("https://www.facebook.com/jjsjo/", "test", "", "");
            int port = inside.getAddress().getPort();
            assertThrows(IOException.class, () -> facebook.download("http://127.0.0.1:" + port + "/picture.jpg"));
            assertThrows(IOException.class, () -> facebook.download("https://localhost:" + port + "/picture.jpg"));
            assertEquals(0, asked.get());
        } finally {
            inside.stop(0);
        }
    }
}
