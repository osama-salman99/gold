package work.osmosis.gold.source;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The Syndicate's Facebook page, read the way a search engine sees it. A logged-out browser only gets the login
 * wall. Since 2026-10-26 crawlers get it too, on the page itself or on its photos tab, and which of the two flips
 * by the hour and by address. Both list the newest pictures, newest first, so whichever answers is used. Each
 * photo's own page carries the post's id, publish time and full picture.
 */
@Component
public class FacebookPage {

    /** A post with its picture: ids, Facebook's publish time, and a short-lived address of the picture. */
    public record Post(String id, String photoId, Instant postedAt, String imageUrl) {
    }

    /** New pictures beyond this many in one check wait for the next one, so a long outage doesn't fire a burst. */
    static final int NEWEST = 4;

    private static final Pattern PHOTO = Pattern.compile("\"__typename\":\"Photo\",\"id\":\"(\\d+)\"");
    private static final Pattern POST_ID = Pattern.compile("\"post_id\":\"(\\d+)\"");

    private final String pageUrl;
    private final String userAgent;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public FacebookPage(@Value("${gold.facebook.page-url}") String pageUrl,
            @Value("${gold.facebook.user-agent}") String userAgent) {
        this.pageUrl = pageUrl;
        this.userAgent = userAgent;
    }

    /**
     * The posts behind the newest pictures not yet known, newest first. Only those pictures' own pages are opened,
     * so a quiet check costs one request. Throws when Facebook answers with anything but the page.
     */
    public List<Post> latest(Predicate<String> knownPhoto) throws IOException, InterruptedException {
        List<String> ids = newestPhotos();
        List<Post> posts = new ArrayList<>();
        for (String photoId : ids.subList(0, Math.min(NEWEST, ids.size()))) {
            if (!knownPhoto.test(photoId)) {
                posts.add(photo(photoId, get(pageUrl + "photos/" + photoId + "/")));
            }
        }
        return posts;
    }

    /** The newest pictures' ids, from the photos tab or, when Facebook sends that to its login, the page itself. */
    private List<String> newestPhotos() throws IOException, InterruptedException {
        IOException failed = null;
        for (String url : List.of(pageUrl + "photos/", pageUrl)) {
            try {
                List<String> ids = photoIds(get(url));
                if (!ids.isEmpty()) {
                    return ids;
                }
                throw new IOException("Facebook's " + url + " had no pictures in it");
            } catch (IOException e) {
                if (failed == null) {
                    failed = e;
                } else {
                    failed.addSuppressed(e);
                }
            }
        }
        throw failed;
    }

    /** Downloads a picture. Its address expires within days, so this is done as soon as the post is seen. */
    public byte[] download(String imageUrl) throws IOException, InterruptedException {
        // Only formats the JDK can read: offered AVIF or WebP, the CDN sends those instead.
        HttpRequest req = HttpRequest.newBuilder(request(imageUrl), (n, v) -> true)
                .setHeader("Accept", "image/jpeg,image/png").build();
        HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (res.statusCode() != 200 || res.body().length < 1000) {
            throw new IOException("The picture could not be downloaded (" + res.statusCode() + ")");
        }
        return res.body();
    }

    /** The pictures on the photos tab or the page's photo grid, newest first. Each id is kept once. */
    static List<String> photoIds(String html) {
        List<String> ids = new ArrayList<>();
        for (Matcher m = PHOTO.matcher(html); m.find(); ) {
            if (!ids.contains(m.group(1))) {
                ids.add(m.group(1));
            }
        }
        return ids;
    }

    /**
     * A photo's own page: the photo's entry holds its publish time and full-size picture, and the post it belongs to
     * is named elsewhere on the page. A photo posted outside any post is its own post.
     */
    static Post photo(String photoId, String html) throws IOException {
        Matcher m = Pattern.compile("\"id\":\"" + photoId
                + "\".{0,2000}?\"created_time\":(\\d{10}),\"image\":\\{\"uri\":\"(https:\\\\/\\\\/scontent[^\"]+)\"")
                .matcher(html);
        if (!m.find()) {
            throw new IOException("Photo " + photoId + "'s page had no picture in it (" + html.length() + " characters)");
        }
        Matcher post = POST_ID.matcher(html);
        Instant postedAt = Instant.ofEpochSecond(Long.parseLong(m.group(1)));
        return new Post(post.find() ? post.group(1) : photoId, photoId, postedAt, unescape(m.group(2)));
    }

    /** A string as it sits inside the page's JSON: slashes and other characters escaped. */
    static String unescape(String s) {
        Matcher u = Pattern.compile("\\\\u([0-9a-fA-F]{4})").matcher(s.replace("\\/", "/"));
        StringBuilder out = new StringBuilder();
        while (u.find()) {
            u.appendReplacement(out, Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(u.group(1), 16))));
        }
        return u.appendTail(out).toString();
    }

    /** A page's HTML. Facebook moves its own addresses around, so a hop or two within www.facebook.com is followed;
     * anywhere else, such as a login page, is a failure. */
    private String get(String url) throws IOException, InterruptedException {
        HttpResponse<String> res = http.send(request(url), HttpResponse.BodyHandlers.ofString());
        for (int hops = 0; hops < 3 && res.statusCode() / 100 == 3; hops++) {
            URI next = res.headers().firstValue("location").map(l -> URI.create(url).resolve(l)).orElse(null);
            if (next == null || !"https".equals(next.getScheme()) || !"www.facebook.com".equals(next.getHost())
                    || next.getPath().startsWith("/login")) {
                break;
            }
            res = http.send(request(next.toString()), HttpResponse.BodyHandlers.ofString());
        }
        if (res.statusCode() != 200) {
            throw new IOException("Facebook answered " + res.statusCode()
                    + res.headers().firstValue("location").map(l -> " to " + l).orElse(""));
        }
        return res.body();
    }

    private HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", userAgent)
                .header("Accept-Language", "en")
                .build();
    }
}
