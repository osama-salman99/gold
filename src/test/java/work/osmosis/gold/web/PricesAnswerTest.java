package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import work.osmosis.gold.domain.PricePost;
import work.osmosis.gold.domain.PricePostRepository;

/** The prices answer is built once per change: it keeps its shape, and a new post still shows on the next ask. */
@SpringBootTest(properties = {"SSO_SIGNING_KEY=" + TestCookies.KEY,
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data",
        // Nothing listens here, so the background check never reaches Facebook from a test.
        "gold.facebook.page-url=http://127.0.0.1:9/",
        "osmosis.auth.lookup-url=http://127.0.0.1:9/api/me"
})
@AutoConfigureMockMvc
class PricesAnswerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PricePostRepository repo;

    static PricePost priced(String id, Instant at, String k21) {
        PricePost p = new PricePost(id, id, at, id + ".jpg");
        p.setPrices(LocalDateTime.of(2026, 11, 1, 10, 0), new BigDecimal("96.500"), new BigDecimal("93.000"),
                new BigDecimal(k21), new BigDecimal("81.000"), new BigDecimal("72.700"), new BigDecimal("68.500"));
        return p;
    }

    JsonNode ask(MvcResult r) throws Exception {
        return JsonMapper.builder().build().readTree(r.getResponse().getContentAsString());
    }

    @Test
    void aNewPostShowsOnTheNextAskWithANewTag() throws Exception {
        repo.save(priced("first", Instant.parse("2026-11-01T07:00:00Z"), "84.400"));
        MvcResult one = mvc.perform(get("/api/prices")).andExpect(status().isOk()).andReturn();
        JsonNode a = ask(one);
        List<String> keys = new ArrayList<>(a.propertyNames());
        assertThat(keys).as("the clock first, then the rest as before").containsExactly("now", "lastCheck", "status", "latest", "history");
        assertThat(one.getResponse().getContentType()).startsWith("application/json");
        assertThat(a.get("latest").get("id").asString()).isEqualTo("first");
        assertThat(a.get("latest").get("k21").get("buy").decimalValue()).isEqualByComparingTo("84.400");

        repo.save(priced("second", Instant.parse("2026-11-02T07:00:00Z"), "84.900"));
        MvcResult two = mvc.perform(get("/api/prices").header("If-None-Match", one.getResponse().getHeader("ETag")))
                .andExpect(status().isOk()).andReturn();
        assertThat(two.getResponse().getHeader("ETag")).isNotEqualTo(one.getResponse().getHeader("ETag"));
        JsonNode b = ask(two);
        assertThat(b.get("latest").get("id").asString()).isEqualTo("second");
        assertThat(b.get("history")).hasSize(a.get("history").size() + 1);
        // The clock is new on every ask, the rest is the same build.
        assertThat(b.get("now").asString()).isNotBlank();
    }
}
