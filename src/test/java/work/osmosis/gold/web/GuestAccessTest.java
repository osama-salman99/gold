package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import work.osmosis.gold.domain.PricePostRepository;
import work.osmosis.gold.domain.Purchase;
import work.osmosis.gold.domain.PurchaseRepository;

/**
 * Signed-in people who are not the owner hold what the sign-in service (faked here) says. Everyone still sees the
 * prices; gold:view reads the owner's purchases but cannot add or delete; a guest of another app gets the "no access"
 * page for
 * the Locket, never the login.
 */
@SpringBootTest(properties = {"SSO_SIGNING_KEY=" + TestCookies.KEY,
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data",
        "gold.facebook.page-url=http://127.0.0.1:9/"
})
@AutoConfigureMockMvc
class GuestAccessTest {

    static final FakeAuthServer AUTH = FakeAuthServer.start()
            .grant("alice", "notes:edit")
            .grant("viewer", "gold:view");

    @DynamicPropertySource
    static void lookup(DynamicPropertyRegistry registry) {
        registry.add("osmosis.auth.lookup-url", AUTH::url);
    }

    @AfterAll
    static void stop() {
        AUTH.close();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    PurchaseRepository purchases;

    @Autowired
    PricePostRepository posts;

    long bought;

    @BeforeEach
    void aPurchase() throws Exception {
        PricePicture.ensure(posts);
        purchases.deleteAll();
        bought = purchases.save(new Purchase(LocalDate.of(2025, 1, 1), "k21", new BigDecimal("10.000"),
                new BigDecimal("600.000"), Instant.now())).getId();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/index.html", "/app.js", "/api/prices", PricePicture.PATH})
    void anotherAppsGuestStillSeesThePrices(String path) throws Exception {
        mvc.perform(get(path).cookie(TestCookies.alice())).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/purchases", "/mine", "/osmosis/me"})
    void anotherAppsGuestGetsTheNoAccessPage(String path) throws Exception {
        mvc.perform(get(path).cookie(TestCookies.alice()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(content().string(containsString("Ask the owner for access.")))
                .andExpect(content().string(containsString("Gold")))
                .andExpect(content().string(containsString("https://auth.example.test/logout?next=")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/purchases", "/api/csrf", "/osmosis/me"})
    void anotherAppsGuestGetsNoAccessAsJson(String path) throws Exception {
        mvc.perform(get(path).cookie(TestCookies.alice()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(content().json("{\"error\":\"no access\"}", JsonCompareMode.STRICT));
    }

    /** The page asks with fetch's default Accept and shows the Locket's sign-in card on a 403 (app.js loadMine). */
    @Test
    void thePagesOwnRequestIsRefusedNotRedirected() throws Exception {
        mvc.perform(get("/api/purchases").cookie(TestCookies.alice()).header("Accept", "*/*"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void anotherAppsGuestCannotAdd() throws Exception {
        mvc.perform(post("/api/purchases").cookie(TestCookies.alice()).with(csrf()).accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"karat\":\"k21\",\"grams\":10,\"paid\":800}"))
                .andExpect(status().isForbidden())
                .andExpect(content().json("{\"error\":\"no access\"}", JsonCompareMode.STRICT));
        assertThat(purchases.count()).isEqualTo(1);
    }

    @Test
    void aViewerReadsThePurchases() throws Exception {
        mvc.perform(get("/api/purchases").cookie(TestCookies.guest("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.purchases", hasSize(1)));
        mvc.perform(get("/api/csrf").cookie(TestCookies.guest("viewer"))).andExpect(status().isOk());
        mvc.perform(get("/mine").cookie(TestCookies.guest("viewer")))
                .andExpect(status().isFound()).andExpect(header().string("Location", "/#locket"));
        mvc.perform(get("/").cookie(TestCookies.guest("viewer"))).andExpect(status().isOk());
    }

    @Test
    void aViewerIsToldOnlyGoldPrivileges() throws Exception {
        mvc.perform(get("/osmosis/me").cookie(TestCookies.guest("viewer")))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"user\":\"viewer\",\"owner\":false,\"privileges\":[\"gold:view\"]}",
                        JsonCompareMode.STRICT));
    }

    @Test
    void aViewerCannotAddCorrectOrDelete() throws Exception {
        mvc.perform(put("/api/purchases/" + bought).cookie(TestCookies.guest("viewer")).with(csrf())
                        .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"karat\":\"k18\",\"grams\":1,\"paid\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(content().json("{\"error\":\"forbidden\"}", JsonCompareMode.STRICT));
        assertThat(purchases.findAll()).extracting(Purchase::getKarat).containsExactly("k21");
        mvc.perform(post("/api/purchases").cookie(TestCookies.guest("viewer")).with(csrf())
                        .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"karat\":\"k21\",\"grams\":10,\"paid\":800}"))
                .andExpect(status().isForbidden())
                .andExpect(content().json("{\"error\":\"forbidden\"}", JsonCompareMode.STRICT));
        mvc.perform(delete("/api/purchases/" + bought).cookie(TestCookies.guest("viewer")).with(csrf())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().json("{\"error\":\"forbidden\"}", JsonCompareMode.STRICT));
        assertThat(purchases.findAll()).extracting(Purchase::getId).containsExactly(bought);
    }
}
