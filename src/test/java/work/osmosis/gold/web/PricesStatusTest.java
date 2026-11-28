package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import work.osmosis.gold.source.Tracker;

/** The warning beside the post time waits for two missed checks, also right after Gold has started. */
@SpringBootTest(properties = {"SSO_SIGNING_KEY=" + TestCookies.KEY,
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data-status",
        // Nothing listens here, so every check fails, as when Facebook sends Gold to its login.
        "gold.facebook.page-url=http://127.0.0.1:9/",
        "osmosis.auth.lookup-url=http://127.0.0.1:9/api/me"
})
@AutoConfigureMockMvc
class PricesStatusTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Tracker tracker;

    /** A deploy starts a fresh copy; one failed first check there is not yet a reason to say the price may be old. */
    @Test
    void oneFailedCheckRightAfterAStartShowsNoWarning() throws Exception {
        tracker.check();
        assertThat(tracker.lastError()).as("the check failed").isNotNull();
        String body = mvc.perform(get("/api/prices")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonMapper.builder().build().readTree(body).get("status").asString()).isEqualTo("ok");
    }
}
