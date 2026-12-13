package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.MockMvc;
import work.osmosis.gold.domain.PurchaseRepository;

/**
 * The owner is whoever the sign-in service (faked here, checking signatures with the test key) says is the owner.
 * Their cookie (the contract's v1 vector) opens the Locket, adding and deleting included. Once the sign-in service
 * has vouched for a cookie, it keeps working while that service restarts; a cookie it never vouched for, or one it
 * refuses, goes to the sign-in page.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data",
        // Nothing listens here, so the background check never reaches Facebook from a test.
        "gold.facebook.page-url=http://127.0.0.1:9/"
})
@AutoConfigureMockMvc
class OwnerAccessTest {

    static final FakeAuthServer AUTH = FakeAuthServer.start(TestCookies.KEY);

    @DynamicPropertySource
    static void lookup(DynamicPropertyRegistry registry) {
        registry.add("osmosis.auth.lookup-url", AUTH::url);
    }

    @AfterAll
    static void stopAuth() {
        AUTH.close();
    }

    /** Each new cookie gets its own expiry, so the wall has never seen it (it remembers answers per cookie). */
    private static final AtomicLong NEXT_EXP = new AtomicLong(Instant.now().getEpochSecond() + 3600);

    @Autowired
    MockMvc mvc;

    @Autowired
    PurchaseRepository purchases;

    @BeforeEach
    void empty() {
        purchases.deleteAll();
    }

    /** The sign-in service is back to answering the owner as the owner. */
    @AfterEach
    void signInServiceUp() {
        AUTH.owner("owner");
    }

    private static Cookie freshOwnerCookie(String key) {
        return new Cookie("osmosis_sso", TestCookies.v1(key, "owner", NEXT_EXP.incrementAndGet()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/api/prices", "/api/purchases", "/api/csrf"})
    void theOwnerGetsIn(String path) throws Exception {
        mvc.perform(get(path).cookie(TestCookies.owner())).andExpect(status().isOk());
    }

    @Test
    void theOwnerIsWhoeverTheSignInServiceSaysIsTheOwner() throws Exception {
        int before = AUTH.hits("owner");
        mvc.perform(get("/api/purchases").cookie(freshOwnerCookie(TestCookies.KEY))).andExpect(status().isOk());
        assertThat(AUTH.hits("owner")).isEqualTo(before + 1);
    }

    @Test
    void theSignInLinkTakesTheOwnerToTheLocket() throws Exception {
        mvc.perform(get("/mine").cookie(TestCookies.owner()))
                .andExpect(status().isFound()).andExpect(header().string("Location", "/#locket"));
    }

    @Test
    void theOwnerAddsAndDeletes() throws Exception {
        String body = mvc.perform(post("/api/purchases").cookie(TestCookies.owner()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"karat\":\"k21\",\"grams\":10,\"paid\":800}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.purchases", hasSize(1)))
                .andReturn().getResponse().getContentAsString();
        long id = com.jayway.jsonpath.JsonPath.<Number>read(body, "$.purchases[0].id").longValue();
        mvc.perform(delete("/api/purchases/" + id).cookie(TestCookies.owner()).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.purchases", hasSize(0)));
    }

    @Test
    void theOwnerHoldsEverything() throws Exception {
        mvc.perform(get("/osmosis/me").cookie(TestCookies.owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner").value(true))
                .andExpect(jsonPath("$.privileges[0]").value("*"));
    }

    @Test
    void theOwnerKeepsAddingAndDeletingWhileTheSignInServiceRestarts() throws Exception {
        Cookie owner = freshOwnerCookie(TestCookies.KEY);
        mvc.perform(get("/api/purchases").cookie(owner)).andExpect(status().isOk());
        AUTH.fail("owner", 503);
        String body = mvc.perform(post("/api/purchases").cookie(owner).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"karat\":\"k21\",\"grams\":10,\"paid\":800}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.purchases", hasSize(1)))
                .andReturn().getResponse().getContentAsString();
        long id = com.jayway.jsonpath.JsonPath.<Number>read(body, "$.purchases[0].id").longValue();
        mvc.perform(delete("/api/purchases/" + id).cookie(owner).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.purchases", hasSize(0)));
    }

    @Test
    void anOwnersCookieNobodyVouchedForIsNotEnoughWhileTheSignInServiceIsAway() throws Exception {
        AUTH.fail("owner", 503);
        mvc.perform(get("/api/purchases").cookie(freshOwnerCookie(TestCookies.KEY)))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://auth.example.test/?next=")));
    }

    @Test
    void aCookieTheSignInServiceRefusesGoesToTheLogin() throws Exception {
        // Signed with some other key: the sign-in service answers 401, as for a forged cookie.
        mvc.perform(get("/api/purchases").cookie(freshOwnerCookie("not-the-sign-in-key")))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://auth.example.test/?next=")));
        // A guest signed out everywhere: a fresh sign-in, never the "no access" page.
        AUTH.unauthorized("signed-out-guest");
        mvc.perform(get("/mine").cookie(TestCookies.guest("signed-out-guest")).accept(MediaType.TEXT_HTML))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://auth.example.test/?next=")));
    }

    @Test
    void aGuestNobodyVouchedForIsSignedOutWhileTheSignInServiceIsAway() throws Exception {
        AUTH.fail("viewer-while-down", 503);
        mvc.perform(get("/api/purchases").cookie(TestCookies.guest("viewer-while-down")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://auth.example.test/?next=")));
    }
}
