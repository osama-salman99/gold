package work.osmosis.gold.source;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Loads older posts collected by hand: data/import/posts.json ([{photoId, postId?, createdAt (unix seconds),
 * imageFile}]) with the pictures beside it in data/import/images/. Runs at start-up, skips posts already known and
 * renames the file to posts.json.done, so dropping a new file in and restarting is all it takes. Afterwards, kept
 * pictures without prices are read again when the reader has learned more since.
 */
@Component
public class HistoryImport {

    private static final Logger log = LoggerFactory.getLogger(HistoryImport.class);

    private final Posts posts;
    private final Path dir;

    public HistoryImport(Posts posts, @Value("${gold.data-dir}") String dataDir) {
        this.posts = posts;
        this.dir = Path.of(dataDir, "import");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() throws IOException {
        load();
        int filled = posts.rereadUnpriced();
        if (filled > 0) {
            log.info("Read older pictures again: {} gained prices", filled);
        }
    }

    void load() throws IOException {
        Path file = dir.resolve("posts.json");
        if (!Files.exists(file)) {
            return;
        }
        List<Map<String, Object>> rows = new ObjectMapper().readValue(file.toFile(), new TypeReference<>() { });
        int added = 0;
        int priced = 0;
        for (Map<String, Object> row : rows) {
            String photoId = String.valueOf(row.get("photoId"));
            String id = row.get("postId") instanceof String s && !s.isBlank() ? s : photoId;
            Path picture = dir.resolve("images").resolve(String.valueOf(row.get("imageFile"))).normalize();
            if (posts.known(id, photoId) || !picture.startsWith(dir) || !Files.exists(picture)) {
                continue;
            }
            Instant at = Instant.ofEpochSecond(((Number) row.get("createdAt")).longValue());
            added++;
            if (posts.add(id, photoId, at, Files.readAllBytes(picture)).hasPrices()) {
                priced++;
            }
        }
        Files.move(file, dir.resolve("posts.json.done"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        log.info("History import: {} posts added, {} with prices", added, priced);
    }
}
