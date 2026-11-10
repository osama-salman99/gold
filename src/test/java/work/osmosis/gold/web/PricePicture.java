package work.osmosis.gold.web;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import work.osmosis.gold.domain.PricePost;
import work.osmosis.gold.domain.PricePostRepository;

/** One post with its picture on disk, so the public picture route has something to answer with. */
final class PricePicture {

    static final String PATH = "/api/image/test-post";

    private PricePicture() {
    }

    static void ensure(PricePostRepository repo) throws Exception {
        Path file = Files.createDirectories(Path.of("build/test-data/images")).resolve("test-post.jpg");
        Files.write(file, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9});
        if (!repo.existsById("test-post")) {
            repo.save(new PricePost("test-post", "test-post", Instant.now(), "test-post.jpg"));
        }
    }
}
