package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class FacebookPageTest {

    @Test
    void listsTheNewestPicturesFromTheRealPhotosTab() throws IOException {
        List<String> ids = FacebookPage.photoIds(sample("facebook-photos.html"));
        assertEquals(List.of("1630306438893801", "1629996125591499", "1629295048994940", "1628990769025368"), ids);
    }

    @Test
    void listsTheNewestPicturesFromTheRealPageItself() throws IOException {
        // The page's photo grid, for when Facebook sends the photos tab to its login.
        List<String> ids = FacebookPage.photoIds(sample("facebook-page.html"));
        assertEquals(List.of("1630306438893801", "1629996125591499", "1629295048994940", "1628990769025368",
                "1628311765759935"), ids);
    }

    @Test
    void readsThePostTimeAndFullPictureFromARealPhotoPage() throws IOException {
        FacebookPage.Post p = FacebookPage.photo("1630306438893801", sample("facebook-photo.html"));
        assertEquals("1630306458893799", p.id());
        assertEquals("1630306438893801", p.photoId());
        assertEquals(Instant.ofEpochSecond(1793023249L), p.postedAt());
        assertTrue(p.imageUrl().startsWith("https://scontent-fra3-1.xx.fbcdn.net/v/"), p.imageUrl());
        assertTrue(p.imageUrl().contains("ctp=s600x1098&"), p.imageUrl());
    }

    @Test
    void keepsEachPictureOnceInTheTabsOrder() {
        String html = photo("902") + photo("901") + photo("902");
        assertEquals(List.of("902", "901"), FacebookPage.photoIds(html));
    }

    @Test
    void aPhotoOutsideAnyPostIsItsOwnPost() throws IOException {
        String html = "{\"id\":\"903\",\"owner\":{\"id\":\"1\"},\"created_time\":1700000000,"
                + "\"image\":{\"uri\":\"https:\\/\\/scontent.example\\/c.jpg\"}}";
        FacebookPage.Post p = FacebookPage.photo("903", html);
        assertEquals("903", p.id());
        assertEquals("https://scontent.example/c.jpg", p.imageUrl());
    }

    @Test
    void readsThePictureAddressFacebookGivesCrawlers() throws IOException {
        // As Facebook served the photo of 2026-10-31 11:26 to Cloudflare: a lookaside address, not scontent.
        String html = "{\"__typename\":\"Photo\",\"id\":\"1635281185062993\",\"owner\":{\"id\":\"1\"},"
                + "\"created_time\":1793435227,\"image\":{\"uri\":\"https:\\/\\/lookaside.fbsbx.com\\/lookaside"
                + "\\/crawler\\/media\\/?media_id=1635281185062993\",\"width\":600,\"height\":1100}}"
                + "\"post_id\":\"1635281228396322\"";
        FacebookPage.Post p = FacebookPage.photo("1635281185062993", html);
        assertEquals("1635281228396322", p.id());
        assertEquals(Instant.ofEpochSecond(1793435227L), p.postedAt());
        assertEquals("https://lookaside.fbsbx.com/lookaside/crawler/media/?media_id=1635281185062993", p.imageUrl());
    }

    @Test
    void refusesAPageWithoutThePicture() {
        assertThrows(IOException.class, () -> FacebookPage.photo("903", "<html>login</html>"));
    }

    @Test
    void decodesEscapedCharacters() {
        assertEquals("https://x/y?a=1&b=2", FacebookPage.unescape("https:\\/\\/x\\/y?a=1\\u0026b=2"));
    }

    private String sample(String name) throws IOException {
        try (var in = getClass().getResourceAsStream("/source/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String photo(String id) {
        return "{\"__typename\":\"Photo\",\"id\":\"" + id + "\",\"viewer_image\":{\"uri\":\"x\"}}";
    }
}
