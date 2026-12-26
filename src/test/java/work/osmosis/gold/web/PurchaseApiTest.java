package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import eu.osmosis.auth.core.SsoCookie;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.junit.jupiter.api.AfterAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import work.osmosis.gold.domain.Purchase;
import work.osmosis.gold.domain.PurchaseRepository;
import work.osmosis.gold.source.Tracker;

/** Purchases are personal: only a signed-in visitor sees or changes them, while the prices stay public. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data",
        // Nothing listens here, so the background check never reaches Facebook from a test.
        "gold.facebook.page-url=http://127.0.0.1:9/"
})
@AutoConfigureMockMvc
class PurchaseApiTest {

    static final FakeAuthServer AUTH = FakeAuthServer.start(TestCookies.KEY);

    @DynamicPropertySource
    static void lookup(DynamicPropertyRegistry registry) {
        registry.add("osmosis.auth.lookup-url", AUTH::url);
    }

    @AfterAll
    static void stopAuth() {
        AUTH.close();
    }

    private static final Cookie SIGNED_IN = new Cookie(SsoCookie.NAME,
            SsoCookie.mint(TestCookies.KEY, "owner", System.currentTimeMillis() / 1000 + 3600));

    @Autowired
    MockMvc mvc;

    @Autowired
    PurchaseRepository purchases;

    @BeforeEach
    void empty() {
        purchases.deleteAll();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
        return b.cookie(SIGNED_IN).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void pricesAndThePageStayPublic() throws Exception {
        mvc.perform(get("/api/prices")).andExpect(status().isOk());
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/app.js")).andExpect(status().isOk());
    }

    @Test
    void purchasesNeedTheLogin() throws Exception {
        mvc.perform(get("/api/purchases"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://auth.example.test/?next=")));
        mvc.perform(post("/api/purchases").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"karat\":\"k21\",\"grams\":10,\"paid\":800}"))
                .andExpect(status().isFound());
        mvc.perform(delete("/api/purchases/1").with(csrf())).andExpect(status().isFound());
        mvc.perform(put("/api/purchases/1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"karat\":\"k21\",\"grams\":10,\"paid\":800}"))
                .andExpect(status().isFound());
        mvc.perform(get("/mine")).andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://auth.example.test/")));
        mvc.perform(get("/api/purchases").cookie(new Cookie(SsoCookie.NAME, "forged"))).andExpect(status().isFound());
        org.junit.jupiter.api.Assertions.assertEquals(0, purchases.count());
    }

    @Test
    void addsListsAndDeletesPurchases() throws Exception {
        mvc.perform(json(post("/api/purchases"), "{\"boughtOn\":\"2025-01-01\",\"karat\":\"k21\",\"grams\":10,\"paid\":600}"))
                .andExpect(status().isOk());
        String body = mvc.perform(json(post("/api/purchases"), "{\"boughtOn\":\"2026-01-15\",\"karat\":\"k21\",\"grams\":\"5.25\",\"paid\":400}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchases", hasSize(2)))
                // Newest purchase first.
                .andExpect(jsonPath("$.purchases[0].boughtOn").value("2026-01-15"))
                .andExpect(jsonPath("$.purchases[0].grams").value(5.25))
                .andExpect(jsonPath("$.purchases[1].paid").value(600))
                .andReturn().getResponse().getContentAsString();
        long id = com.jayway.jsonpath.JsonPath.<Number>read(body, "$.purchases[0].id").longValue();

        mvc.perform(get("/api/purchases").cookie(SIGNED_IN))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.purchases", hasSize(2)));
        mvc.perform(delete("/api/purchases/" + id).cookie(SIGNED_IN).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchases", hasSize(1)))
                .andExpect(jsonPath("$.purchases[0].boughtOn").value("2025-01-01"));

        // Deleted by mistake: off the list and no longer correctable, but still stored as it was.
        Purchase kept = purchases.findById(id).orElseThrow();
        assertThat(kept.getDeletedAt()).isNotNull();
        assertThat(kept.getGrams()).isEqualByComparingTo("5.25");
        mvc.perform(json(put("/api/purchases/" + id), "{\"karat\":\"k21\",\"grams\":10,\"paid\":800}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void correctsAPurchaseInPlace() throws Exception {
        mvc.perform(json(post("/api/purchases"), "{\"boughtOn\":\"2025-01-01\",\"karat\":\"k21\",\"grams\":10,\"paid\":600}"))
                .andExpect(status().isOk());
        String body = mvc.perform(json(post("/api/purchases"), "{\"boughtOn\":\"2026-01-15\",\"karat\":\"k21\",\"grams\":5,\"paid\":400}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = com.jayway.jsonpath.JsonPath.<Number>read(body, "$.purchases[0].id").longValue();

        // 5 g was meant to be 5.5 g of 18K, bought a day earlier: the same purchase, corrected.
        mvc.perform(json(put("/api/purchases/" + id), "{\"boughtOn\":\"2026-01-14\",\"karat\":\"k18\",\"grams\":\"5.5\",\"paid\":400}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchases", hasSize(2)))
                .andExpect(jsonPath("$.purchases[0].id").value(id))
                .andExpect(jsonPath("$.purchases[0].boughtOn").value("2026-01-14"))
                .andExpect(jsonPath("$.purchases[0].karat").value("k18"))
                .andExpect(jsonPath("$.purchases[0].grams").value(5.5));
        // The same checks as a new purchase, and nothing changes when one fails.
        mvc.perform(json(put("/api/purchases/" + id), "{\"karat\":\"k21\",\"grams\":0,\"paid\":400}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/purchases").cookie(SIGNED_IN)).andExpect(jsonPath("$.purchases[0].grams").value(5.5));
        mvc.perform(json(put("/api/purchases/999999"), "{\"karat\":\"k21\",\"grams\":1,\"paid\":80}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void refusesWhatCannotBeRight() throws Exception {
        String tomorrow = LocalDate.now(Tracker.AMMAN).plusDays(1).toString();
        for (String bad : new String[] {
                "{\"karat\":\"k22\",\"grams\":10,\"paid\":800}",
                "{\"karat\":\"k21\",\"grams\":0,\"paid\":800}",
                "{\"karat\":\"k21\",\"grams\":10,\"paid\":-1}",
                "{\"karat\":\"k21\",\"grams\":10}",
                "{\"boughtOn\":\"" + tomorrow + "\",\"karat\":\"k21\",\"grams\":10,\"paid\":800}"}) {
            mvc.perform(json(post("/api/purchases"), bad)).andExpect(status().isBadRequest());
        }
        org.junit.jupiter.api.Assertions.assertEquals(0, purchases.count());
    }
}
