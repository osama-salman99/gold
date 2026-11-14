package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import work.osmosis.gold.domain.PricePostRepository;

/** The page asks for the prices every minute; while nothing has changed it gets a bodiless "not modified" back. */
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
class PricesRevalidationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PricePostRepository posts;

    @BeforeEach
    void aPicture() throws Exception {
        PricePicture.ensure(posts);
    }

    @Test
    void anUnchangedListAnswersNotModified() throws Exception {
        MvcResult first = mvc.perform(get("/api/prices")).andExpect(status().isOk()).andReturn();
        String tag = first.getResponse().getHeader("ETag");
        assertThat(tag).as("the prices carry a version tag").isNotBlank();
        // A second later the server's clock has moved on, but the prices have not: same tag, nothing sent.
        Thread.sleep(1100);
        MvcResult again = mvc.perform(get("/api/prices").header("If-None-Match", tag))
                .andExpect(status().isNotModified()).andReturn();
        assertThat(again.getResponse().getContentAsByteArray()).isEmpty();
        // Through Cloudflare the tag comes back weakened; that must still count as a match.
        mvc.perform(get("/api/prices").header("If-None-Match", "W/" + tag)).andExpect(status().isNotModified());
    }

    @Test
    void aDifferentTagGetsTheWholeList() throws Exception {
        mvc.perform(get("/api/prices").header("If-None-Match", "\"something-else\"")).andExpect(status().isOk());
    }
}
