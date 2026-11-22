package work.osmosis.gold.web;

import eu.osmosis.auth.core.PublicEndpoint;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import work.osmosis.gold.domain.PricePost;
import work.osmosis.gold.domain.PricePostRepository;
import work.osmosis.gold.source.Posts;
import work.osmosis.gold.source.Tracker;

/** What the page shows: every post with prices, the newest on top, and the official pictures behind them. */
@RestController
@PublicEndpoint // the prices and the Syndicate's pictures are for everyone, signed in or not
public class PriceController {

    private final PricePostRepository repo;
    private final Posts posts;
    private final Tracker tracker;
    private final ObjectMapper mapper;

    public PriceController(PricePostRepository repo, Posts posts, Tracker tracker, ObjectMapper mapper) {
        this.repo = repo;
        this.posts = posts;
        this.tracker = tracker;
        this.mapper = mapper;
    }

    /** The answer as last built, and what it was built from: rebuilt only when one of those changes. */
    private record Built(long changes, long count, Instant checked, String status, long at, byte[] rest, String tag) { }

    // A copy that kept running while a change came only from the other copy (during a deploy) still rebuilds this often.
    private static final long REBUILD_AT_LEAST_EVERY_MS = Duration.ofMinutes(10).toMillis();

    private volatile Built built;

    @GetMapping("/api/prices")
    public ResponseEntity<byte[]> prices() {
        Instant checked = tracker.lastCheck();
        boolean ok = checked != null && Duration.between(checked, Instant.now()).compareTo(tracker.staleAfter()) < 0;
        // Right after a restart nothing has been checked yet; that is not a failure.
        String status = ok || (checked == null && tracker.lastError() == null) ? "ok" : "checking-failed";
        // Read before the posts, so a post saved while they are read makes the next ask build again.
        long changes = posts.changes();
        long count = repo.count();
        Built b = built;
        if (b == null || b.changes() != changes || b.count() != count || !Objects.equals(b.checked(), checked)
                || !b.status().equals(status) || System.currentTimeMillis() - b.at() > REBUILD_AT_LEAST_EVERY_MS) {
            b = build(changes, count, checked, status);
            built = b;
        }
        // Everything but the clock is built once per change (all 900-odd posts took 25-50 ms on every ask); the
        // clock goes in front of it here.
        byte[] now = ("{\"now\":\"" + amman(Instant.now()) + "\",").getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[now.length + b.rest().length - 1];
        System.arraycopy(now, 0, body, 0, now.length);
        System.arraycopy(b.rest(), 1, body, now.length, b.rest().length - 1);
        // The page asks every minute. The tag covers everything but the clock, so while nothing has changed Spring
        // answers 304 with no body instead of the whole history; the page keeps the clock it already has.
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).eTag(b.tag())
                .contentType(MediaType.APPLICATION_JSON).body(body);
    }

    private Built build(long changes, long count, Instant checked, String status) {
        List<PricePost> priced = repo.findAllByOrderByPostedAtAsc().stream().filter(PricePost::hasPrices).toList();
        // The page links only the newest post and its picture, so the history leaves both out: a third of the
        // answer (165 KB instead of 252 for 900-odd posts), less for the phone to read on every open.
        List<Map<String, Object>> history = priced.stream().map(PriceController::point).toList();
        Map<String, Object> rest = new LinkedHashMap<>();
        rest.put("lastCheck", checked == null ? null : amman(checked));
        rest.put("status", status);
        rest.put("latest", priced.isEmpty() ? null : view(priced.getLast()));
        rest.put("history", history);
        byte[] json = mapper.writeValueAsBytes(rest);
        return new Built(changes, count, checked, status, System.currentTimeMillis(), json,
                tag(new String(json, StandardCharsets.UTF_8)));
    }

    static String tag(String content) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(hash, 0, 12) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The Syndicate's own picture for a post: never changes, so the browser may keep it. */
    @GetMapping("/api/image/{id}")
    public ResponseEntity<Resource> image(@PathVariable String id) {
        PricePost post = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Path file = posts.image(post);
        if (!Files.exists(file)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .contentType(MediaTypeFactory.getMediaType(file.toString()).orElse(MediaType.IMAGE_JPEG))
                .body(new FileSystemResource(file));
    }

    /** The newest post in full: its prices, and where its post and picture are. */
    static Map<String, Object> view(PricePost p) {
        Map<String, Object> m = point(p);
        m.put("url", p.getId().equals(p.getPhotoId())
                ? "https://www.facebook.com/photo/?fbid=" + p.getPhotoId()
                : "https://www.facebook.com/jjsjo/posts/" + p.getId());
        m.put("image", "/api/image/" + p.getId());
        return m;
    }

    /** A post on the chart: when, and its prices. */
    static Map<String, Object> point(PricePost p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("postedAt", amman(p.getPostedAt()));
        m.put("stampedAt", p.getStampedAt() == null ? null
                : p.getStampedAt().atZone(Tracker.AMMAN).toOffsetDateTime().toString());
        m.put("k24", pair(p.getK24Sell(), p.getK24Buy()));
        m.put("k21", pair(p.getK21Sell(), p.getK21Buy()));
        m.put("k18", pair(p.getK18Sell(), p.getK18Buy()));
        return m;
    }

    // The picture (and the database) name prices from the shop's side; the API names them from yours: "buy" is what
    // you pay a shop per gram (the shop's sell price, 82.300 for 21K, say), "sell" what a shop pays you for it.
    private static Map<String, BigDecimal> pair(BigDecimal shopSells, BigDecimal shopBuys) {
        return shopSells == null || shopBuys == null ? null : Map.of("buy", shopSells, "sell", shopBuys);
    }

    private static String amman(Instant i) {
        return OffsetDateTime.ofInstant(i, Tracker.AMMAN).toString();
    }
}
