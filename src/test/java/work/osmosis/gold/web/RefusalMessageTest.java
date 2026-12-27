package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.junit.jupiter.api.AfterAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import work.osmosis.gold.source.Tracker;

/**
 * A refused purchase says why, through a real server: the words come from the error page Spring builds, which
 * MockMvc never runs. Until this was checked the page could only say "That did not save (400)."
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        // This test talks plain http, over which a browser (and this cookie jar) never sends a Secure cookie.
        "server.servlet.session.cookie.secure=false",
        "gold.data-dir=build/test-data",
        // Nothing listens here, so the background check never reaches Facebook from a test.
        "gold.facebook.page-url=http://127.0.0.1:9/"
})
class RefusalMessageTest {

    static final FakeAuthServer AUTH = FakeAuthServer.start(TestCookies.KEY);

    @DynamicPropertySource
    static void lookup(DynamicPropertyRegistry registry) {
        registry.add("osmosis.auth.lookup-url", AUTH::url);
    }

    @AfterAll
    static void stopAuth() {
        AUTH.close();
    }

    @LocalServerPort
    int port;

    @Test
    void aFutureDayIsRefusedInWords() throws Exception {
        CookieManager jar = new CookieManager();
        URI base = URI.create("http://127.0.0.1:" + port + "/");
        HttpCookie login = new HttpCookie("osmosis_sso", TestCookies.OWNER_V1);
        login.setPath("/");
        login.setVersion(0);
        jar.getCookieStore().add(base, login);
        HttpClient http = HttpClient.newBuilder().cookieHandler(jar).build();

        HttpResponse<String> token = http.send(HttpRequest.newBuilder(base.resolve("/api/csrf")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(token.statusCode()).isEqualTo(200);
        JsonNode t = JsonMapper.builder().build().readTree(token.body());

        String tomorrow = LocalDate.now(Tracker.AMMAN).plusDays(1).toString();
        HttpResponse<String> refused = http.send(HttpRequest.newBuilder(base.resolve("/api/purchases"))
                        .header(t.get("headerName").asString(), t.get("token").asString())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "{\"boughtOn\":\"" + tomorrow + "\",\"karat\":\"k21\",\"grams\":10,\"paid\":800}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(refused.statusCode()).isEqualTo(400);
        assertThat(refused.body()).contains("The day you bought it can't be in the future.");
    }
}
