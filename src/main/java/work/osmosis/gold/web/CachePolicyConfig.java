package work.osmosis.gold.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import org.springframework.boot.servlet.filter.OrderedFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets the browser keep this page in memory while the tab is in the background.
 *
 * <p>Spring Security stamps {@code Cache-Control: no-store} on every response, which is right for
 * an API but wrong for a page: a document marked {@code no-store} is barred from the browser's
 * back/forward cache, so coming back to the app (or back from a link) re-runs the whole page — the prices are
 * fetched again and the page jumps back to its top, with everything that was open closed again. Marking the document {@code no-cache}
 * instead keeps the freshness guarantee (the browser still asks the server before reusing it) while
 * allowing the tab to be restored as it was left.
 *
 * <p>Only the document is relaxed, and deliberately not the stylesheet or the script: eligibility
 * for that cache is decided by the document's own headers, and anything storable with a static file
 * extension picks up Cloudflare's four-hour browser cache on the way out — which is how a phone
 * ends up running yesterday's script against today's page. Everything else — the API, the pictures,
 * logout — keeps the {@code no-store} default ({@code spring.web.resources.cache.cachecontrol} here, since the
 * prices are public), because the page always asks for the current prices and purchases itself.
 *
 * <p>The stylesheets and the script are asked for with the release in their address ({@code /app.css?v=v70}), and a
 * request naming the running release may be kept for a year, since that address never holds anything else: the phone
 * then opens the app without fetching 84 KB again first (Home Control's way). A request for any other release, or with
 * none, keeps {@code no-store}, so an old page can never pin a new file under its old address.
 *
 * <p>The filter sits <em>outside</em> Spring Security so that its header is already on the response
 * when Security comes to write its own, and it holds the header against later writes: Security's
 * cache headers are set once the rest of the chain has run, which is after any controller has had
 * its say.
 */
@Configuration
class CachePolicyConfig {

    /** The document, and nothing else. */
    private static boolean restorable(String path) {
        return "/".equals(path) || "/index.html".equals(path);
    }

    /**
     * The files the page needs before it can draw, kept when asked for under the running release; and the favicon,
     * which the tab icon and the name's logo both ask for at such an address, so an opening fetches it once at most.
     */
    private static final Set<String> VERSIONED = Set.of("/app.css", "/brand.css", "/app.js", "/favicon.svg");

    /** Kept by the phone for a year, as the address changes with every release; only the phone, never a shared cache. */
    static final String KEEP = "private, max-age=31536000, immutable";

    /** The page: stored only by the phone, and asked about again before each use. */
    static final String PAGE = "private, no-cache";

    /** Headers that decide storability, and which nothing downstream may change on these paths. */
    private static final Set<String> PINNED = Set.of("cache-control", "pragma", "expires");

    @Bean
    FilterRegistrationBean<CachePolicyFilter> cachePolicyFilter() throws IOException {
        FilterRegistrationBean<CachePolicyFilter> reg =
                new FilterRegistrationBean<>(new CachePolicyFilter(runningVersion()));
        reg.setOrder(OrderedFilter.REQUEST_WRAPPER_FILTER_MAX_ORDER - 110);
        reg.addUrlPatterns("/*");
        return reg;
    }

    private static String runningVersion() throws IOException {
        try (InputStream in = CachePolicyConfig.class.getResourceAsStream("/osmosis-version")) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        }
    }

    static class CachePolicyFilter extends OncePerRequestFilter {
        private final String version;

        CachePolicyFilter(String version) {
            this.version = version;
        }

        @Override
        protected void doFilterInternal(
                HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            boolean read = "GET".equals(request.getMethod())
                    || "HEAD".equals(request.getMethod());
            String path = request.getRequestURI();
            if (read && restorable(path)) {
                response.setHeader(HttpHeaders.CACHE_CONTROL, PAGE);
            } else if (read && !version.isEmpty() && version.equals(request.getParameter("v")) && VERSIONED.contains(path)) {
                response.setHeader(HttpHeaders.CACHE_CONTROL, KEEP);
            } else {
                chain.doFilter(request, response);
                return;
            }
            chain.doFilter(request, new PinnedCacheHeaders(response));
        }
    }

    /** A response that has already decided how it may be cached and will not be talked out of it. */
    private static class PinnedCacheHeaders extends HttpServletResponseWrapper {
        PinnedCacheHeaders(HttpServletResponse response) {
            super(response);
        }

        private static boolean pinned(String name) {
            return name != null && PINNED.contains(name.toLowerCase(Locale.ROOT));
        }

        @Override
        public void setHeader(String name, String value) {
            if (!pinned(name)) {
                super.setHeader(name, value);
            }
        }

        @Override
        public void addHeader(String name, String value) {
            if (!pinned(name)) {
                super.addHeader(name, value);
            }
        }

        @Override
        public void setDateHeader(String name, long date) {
            if (!pinned(name)) {
                super.setDateHeader(name, date);
            }
        }

        @Override
        public void addDateHeader(String name, long date) {
            if (!pinned(name)) {
                super.addDateHeader(name, date);
            }
        }
    }
}
