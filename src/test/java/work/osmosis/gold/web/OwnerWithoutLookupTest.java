package work.osmosis.gold.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import work.osmosis.gold.domain.PurchaseRepository;

/**
 * The owner's cookie (the contract's v1 vector) opens the Locket, adding and deleting included, with the sign-in service
 * unreachable. A guest, who does need the lookup, then holds nothing.
 */
@SpringBootTest(properties = {"SSO_SIGNING_KEY=" + TestCookies.KEY,
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data",
        // Nothing listens here, so the background check never reaches Facebook from a test.
        "gold.facebook.page-url=http://127.0.0.1:9/",
        // ...and the sign-in service is never reachable: only the owner, who needs no lookup, gets in.
        "osmosis.auth.lookup-url=http://127.0.0.1:9/api/me"
})
@AutoConfigureMockMvc
class OwnerWithoutLookupTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PurchaseRepository purchases;

    @BeforeEach
    void empty() {
        purchases.deleteAll();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/api/prices", "/api/purchases", "/api/csrf"})
    void theOwnerGetsInWithTheLookupDown(String path) throws Exception {
        mvc.perform(get(path).cookie(TestCookies.owner())).andExpect(status().isOk());
    }

    @Test
    void theSignInLinkTakesTheOwnerToTheLocket() throws Exception {
        mvc.perform(get("/mine").cookie(TestCookies.owner()))
                .andExpect(status().isFound()).andExpect(header().string("Location", "/#locket"));
    }

    @Test
    void theOwnerAddsAndDeletesWithTheLookupDown() throws Exception {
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
    void aGuestHoldsNothingWhileTheLookupIsDown() throws Exception {
        mvc.perform(get("/api/purchases").cookie(TestCookies.guest("viewer-while-down")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(content().string(containsString("no access")));
    }
}
