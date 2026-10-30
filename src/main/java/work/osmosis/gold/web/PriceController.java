package work.osmosis.gold.web;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import work.osmosis.gold.domain.PricePost;
import work.osmosis.gold.domain.PricePostRepository;
import work.osmosis.gold.source.Posts;
import work.osmosis.gold.source.Tracker;

/** What the page shows: every post with prices, the newest on top, and the official pictures behind them. */
@RestController
public class PriceController {

    /** Longer than this without a successful check and the page says the prices may be out of date. */
    static final Duration STALE = Duration.ofMinutes(30);

    private final PricePostRepository repo;
    private final Posts posts;
    private final Tracker tracker;

    public PriceController(PricePostRepository repo, Posts posts, Tracker tracker) {
        this.repo = repo;
        this.posts = posts;
        this.tracker = tracker;
    }

    @GetMapping("/api/prices")
    public ResponseEntity<Map<String, Object>> prices() {
        List<Map<String, Object>> history = repo.findAllByOrderByPostedAtAsc().stream()
                .filter(PricePost::hasPrices).map(PriceController::view).toList();
        Instant checked = tracker.lastCheck();
        boolean ok = checked != null && Duration.between(checked, Instant.now()).compareTo(STALE) < 0;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("now", amman(Instant.now()));
        body.put("lastCheck", checked == null ? null : amman(checked));
        // Right after a restart nothing has been checked yet; that is not a failure.
        body.put("status", ok || (checked == null && tracker.lastError() == null) ? "ok" : "checking-failed");
        body.put("latest", history.isEmpty() ? null : history.getLast());
        body.put("history", history);
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(body);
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

    static Map<String, Object> view(PricePost p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("postedAt", amman(p.getPostedAt()));
        m.put("stampedAt", p.getStampedAt() == null ? null
                : p.getStampedAt().atZone(Tracker.AMMAN).toOffsetDateTime().toString());
        m.put("url", p.getId().equals(p.getPhotoId())
                ? "https://www.facebook.com/photo/?fbid=" + p.getPhotoId()
                : "https://www.facebook.com/jjsjo/posts/" + p.getId());
        m.put("image", "/api/image/" + p.getId());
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
