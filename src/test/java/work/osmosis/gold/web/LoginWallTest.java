package work.osmosis.gold.web;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import work.osmosis.gold.domain.PricePostRepository;

/** Without the login: the prices, their pictures, the page and its icons stay public; purchases go to the login. */
@SpringBootTest(properties = {"SSO_SIGNING_KEY=" + TestCookies.KEY,
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data",
        // Nothing listens here, so the background check never reaches Facebook from a test.
        "gold.facebook.page-url=http://127.0.0.1:9/",
        // ...and osmosis-auth is never reachable: only the owner, who needs no lookup, gets in.
        "osmosis.auth.lookup-url=http://127.0.0.1:9/api/me"
})
@AutoConfigureMockMvc
class LoginWallTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PricePostRepository posts;

    @BeforeEach
    void aPicture() throws Exception {
        PricePicture.ensure(posts);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/index.html", "/app.js", "/app.css", "/api/prices", PricePicture.PATH,
            "/manifest.json", "/icon-192.png", "/icon-512.png", "/icon-maskable-512.png", "/startup-light.png",
            "/startup-dark.png", "/favicon.svg", "/favicon.png", "/apple-touch-icon.png", "/brand.css", "/version"})
    void thePricesThePageAndItsIconsStayPublic(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk());
    }

    @Test
    void anUnknownPictureIsMissingNotWalled() throws Exception {
        mvc.perform(get("/api/image/no-such-post")).andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/purchases", "/api/csrf", "/mine", "/osmosis/me"})
    void purchasesAndTheSignInLinkNeedTheLogin(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://auth.example.test/?next=")));
    }
}
