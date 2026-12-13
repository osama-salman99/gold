package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import eu.osmosis.auth.core.SsoCookie;
import jakarta.servlet.http.Cookie;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.junit.jupiter.api.AfterAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The page may be kept in the browser's back/forward cache (no-cache: still checked with the server),
 * so coming back to the app shows the page where it was left. Its stylesheets, script and the API keep no-store.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data",
        // Nothing listens here, so the background check never reaches Facebook from a test.
        "gold.facebook.page-url=http://127.0.0.1:9/"
})
@AutoConfigureMockMvc
class PageCacheTest {

    static final FakeAuthServer AUTH = FakeAuthServer.start(PageCacheTest.KEY);

    @DynamicPropertySource
    static void lookup(DynamicPropertyRegistry registry) {
        registry.add("osmosis.auth.lookup-url", AUTH::url);
    }

    @AfterAll
    static void stopAuth() {
        AUTH.close();
    }

    static final String KEY = "cache-test-key";

    @Autowired private MockMvc mvc;

    @Test
    void thePageMayBeRestoredButItsFilesAndTheApiAreNeverStored() throws Exception {
        Cookie owner = new Cookie(SsoCookie.NAME, SsoCookie.mint(KEY, "owner", System.currentTimeMillis() / 1000 + 3600));
        for (String page : new String[] {"/", "/index.html"}) {
            mvc.perform(get(page).cookie(owner).accept(MediaType.TEXT_HTML, MediaType.ALL))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "private, no-cache"));
        }
        for (String kept : new String[] {"/app.css", "/brand.css", "/app.js", "/api/purchases"}) {
            mvc.perform(get(kept).cookie(owner).accept(MediaType.ALL))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", Matchers.containsString("no-store")));
        }
    }

    /** Asked for under the running release (dev locally, v72 say on the build server), the files may be kept a year; under any other, never. */
    @Test
    void thisReleasesFilesAreKeptAndNoOtherAddress() throws Exception {
        String release;
        try (java.io.InputStream in = PageCacheTest.class.getResourceAsStream("/osmosis-version")) {
            release = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
        }
        for (String file : new String[] {"/app.css", "/brand.css", "/app.js", "/favicon.svg"}) {
            mvc.perform(get(file).param("v", release).accept(MediaType.ALL))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "private, max-age=31536000, immutable"));
            mvc.perform(get(file).param("v", release + "-old").accept(MediaType.ALL))
                    .andExpect(header().string("Cache-Control", Matchers.containsString("no-store")));
        }
        // The page and the stylesheet ask for the favicon under the release, so it is the kept address they use.
        for (String asker : new String[] {"/static/index.html", "/static/app.css"}) {
            try (java.io.InputStream in = PageCacheTest.class.getResourceAsStream(asker)) {
                assertThat(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                        .as(asker).contains("/favicon.svg?v=" + release).doesNotContain("favicon.svg?v=2");
            }
        }
        // The prices keep their own rule (checked with the server every time), release or not.
        mvc.perform(get("/api/prices").param("v", release).accept(MediaType.ALL))
                .andExpect(header().string("Cache-Control", Matchers.not(Matchers.containsString("max-age=31536000"))));
    }
}
