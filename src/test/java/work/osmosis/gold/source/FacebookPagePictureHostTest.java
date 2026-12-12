package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Which picture addresses count as Facebook's own picture servers. */
class FacebookPagePictureHostTest {

    @Test
    void facebooksPictureServersAreAllowed() {
        assertTrue(FacebookPage.facebookPicture("https://scontent-fra3-1.xx.fbcdn.net/v/t39.30808-6/1_n.jpg?_nc_cat=1"));
        assertTrue(FacebookPage.facebookPicture("https://scontent.xx.fbcdn.net/v/a.jpg"));
        assertTrue(FacebookPage.facebookPicture("https://lookaside.fbsbx.com/lookaside/crawler/media/?media_id=1"));
        assertTrue(FacebookPage.facebookPicture("https://SCONTENT-AMS4-1.XX.FBCDN.NET:443/v/a.jpg"));
    }

    @Test
    void anythingElseIsRefused() {
        assertFalse(FacebookPage.facebookPicture("http://scontent.xx.fbcdn.net/v/a.jpg"));
        assertFalse(FacebookPage.facebookPicture("https://fbcdn.net.example.com/a.jpg"));
        assertFalse(FacebookPage.facebookPicture("https://evilfbcdn.net/a.jpg"));
        assertFalse(FacebookPage.facebookPicture("https://fbcdn.net/a.jpg"));
        assertFalse(FacebookPage.facebookPicture("https://x.fbsbx.com/a.jpg"));
        assertFalse(FacebookPage.facebookPicture("https://scontent.xx.fbcdn.net:8221/a.jpg"));
        assertFalse(FacebookPage.facebookPicture("https://a@scontent.xx.fbcdn.net/a.jpg"));
        assertFalse(FacebookPage.facebookPicture("https://127.0.0.1/a.jpg"));
        assertFalse(FacebookPage.facebookPicture("file:///etc/passwd"));
        assertFalse(FacebookPage.facebookPicture("not a link"));
    }
}
