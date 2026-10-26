package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class FacebookPageTest {

    @Test
    void readsTheLatestPostFromTheRealPage() throws IOException {
        String html;
        try (var in = getClass().getResourceAsStream("/source/facebook-posts.html")) {
            html = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        List<FacebookPage.Post> posts = FacebookPage.parse(html);
        assertEquals(1, posts.size());
        FacebookPage.Post p = posts.getFirst();
        assertEquals("1630306458893799", p.id());
        assertEquals("1630306438893801", p.photoId());
        assertEquals(Instant.ofEpochSecond(1793023249L), p.postedAt());
        assertTrue(p.imageUrl().startsWith("https://scontent-fra3-1.xx.fbcdn.net/v/"), p.imageUrl());
        assertTrue(!p.imageUrl().contains("\\"), p.imageUrl());
    }

    @Test
    void keepsEachPostsOwnPictureAndPutsTheNewestFirst() {
        String html = story("111", 1_700_000_000L, "901", "a") + story("222", 1_700_009_000L, "902", "b")
                + story("111", 1_700_000_000L, "901", "a");
        List<FacebookPage.Post> posts = FacebookPage.parse(html);
        assertEquals(List.of("222", "111"), posts.stream().map(FacebookPage.Post::id).toList());
        assertEquals("902", posts.get(0).photoId());
        assertEquals("https://scontent.example/b.jpg", posts.get(0).imageUrl());
        assertEquals("901", posts.get(1).photoId());
        assertEquals("https://scontent.example/a.jpg", posts.get(1).imageUrl());
    }

    @Test
    void decodesEscapedCharacters() {
        assertEquals("https://x/y?a=1&b=2", FacebookPage.unescape("https:\\/\\/x\\/y?a=1\\u0026b=2"));
    }

    private static String story(String id, long time, String photo, String name) {
        return "{\"post_id\":\"" + id + "\",\"creation_time\":" + time + ",\"att\":{\"__typename\":\"Photo\","
                + "\"__isNode\":\"Photo\",\"id\":\"" + photo + "\",\"image\":{\"uri\":\"https:\\/\\/scontent.example\\/"
                + name + ".jpg\"}}}";
    }
}
