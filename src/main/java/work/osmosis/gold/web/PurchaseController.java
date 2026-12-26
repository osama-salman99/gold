package work.osmosis.gold.web;

import eu.osmosis.auth.core.RequiresPrivilege;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import work.osmosis.gold.domain.Purchase;
import work.osmosis.gold.domain.PurchaseRepository;
import work.osmosis.gold.source.Tracker;

/**
 * Your own purchases. Every path here is behind the login wall: only the prices are listed as public in
 * application.yml, so a visitor without the login cookie is sent to the login instead. Reading them needs
 * gold:view, changing them gold:edit.
 */
@RestController
@RequiresPrivilege("gold:view")
public class PurchaseController {

    private static final Logger log = LoggerFactory.getLogger(PurchaseController.class);

    static final Set<String> KARATS = Set.of("k24", "k21", "k18");
    // More than anyone keeps at home, so a slipped digit is refused rather than stored.
    private static final BigDecimal MAX_GRAMS = new BigDecimal("100000");
    private static final BigDecimal MAX_PAID = new BigDecimal("100000000");

    private final PurchaseRepository repo;

    public PurchaseController(PurchaseRepository repo) {
        this.repo = repo;
    }

    /** What the page asks first: an answer means you are signed in, a redirect to the login that you are not. */
    @GetMapping("/api/purchases")
    public ResponseEntity<Map<String, Object>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body());
    }

    public record NewPurchase(LocalDate boughtOn, String karat, BigDecimal grams, BigDecimal paid) {
    }

    @PostMapping("/api/purchases")
    @RequiresPrivilege("gold:edit")
    public ResponseEntity<Map<String, Object>> add(@RequestBody NewPurchase p) {
        LocalDate on = checked(p);
        repo.save(new Purchase(on, p.karat(), scale3(p.grams()), scale3(p.paid()), Instant.now()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body());
    }

    /** A purchase typed wrong is put right in place, with the same checks as a new one. */
    @PutMapping("/api/purchases/{id}")
    @RequiresPrivilege("gold:edit")
    public ResponseEntity<Map<String, Object>> correct(@PathVariable long id, @RequestBody NewPurchase p) {
        Purchase found = repo.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That purchase is gone. Reload the page."));
        LocalDate on = checked(p);
        found.correct(on, p.karat(), scale3(p.grams()), scale3(p.paid()));
        repo.save(found);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body());
    }

    /** The day it was bought, once everything typed has passed the checks; refused with words the page shows. */
    private static LocalDate checked(NewPurchase p) {
        if (p.karat() == null || !KARATS.contains(p.karat())) {
            throw bad("Choose 24K, 21K or 18K.");
        }
        if (p.grams() == null || p.grams().signum() <= 0 || p.grams().compareTo(MAX_GRAMS) > 0) {
            throw bad("Enter how many grams you bought.");
        }
        if (p.paid() == null || p.paid().signum() <= 0 || p.paid().compareTo(MAX_PAID) > 0) {
            throw bad("Enter what you paid in dinars.");
        }
        LocalDate today = LocalDate.now(Tracker.AMMAN);
        LocalDate on = p.boughtOn() == null ? today : p.boughtOn();
        if (on.isAfter(today)) {
            throw bad("The day you bought it can't be in the future.");
        }
        return on;
    }

    /** Takes a purchase off the list. The row stays stored with the time it was deleted, so a mistake can be undone. */
    @DeleteMapping("/api/purchases/{id}")
    @RequiresPrivilege("gold:edit")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable long id) {
        repo.findByIdAndDeletedAtIsNull(id).ifPresent(p -> {
            p.delete(Instant.now());
            repo.save(p);
            log.info("Purchase {} deleted; its row is kept", id);
        });
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body());
    }

    /** The token the page needs before it may change anything. */
    @GetMapping("/api/csrf")
    @RequiresPrivilege("gold:*") // the page asks for it before a change; who may change is checked on the change
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    /** The page's sign-in button: behind the wall, so the login sends you back here, and this back to the page. */
    @GetMapping("/mine")
    @RequiresPrivilege("gold:*")
    public ResponseEntity<Void> mine() {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/#locket")).build();
    }

    private Map<String, Object> body() {
        List<Map<String, Object>> list = repo.findAllByDeletedAtIsNullOrderByBoughtOnDescAddedAtDesc().stream().map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("boughtOn", p.getBoughtOn().toString());
            m.put("karat", p.getKarat());
            m.put("grams", p.getGrams());
            m.put("paid", p.getPaid());
            return m;
        }).toList();
        return Map.of("purchases", list);
    }

    private static BigDecimal scale3(BigDecimal v) {
        return v.setScale(3, RoundingMode.HALF_UP);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
