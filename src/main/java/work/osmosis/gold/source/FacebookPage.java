package work.osmosis.gold.source;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The Syndicate's Facebook page, read the way a search engine sees it. A logged-out browser only gets the login
 * wall. Crawlers sometimes get it too, on the page itself or on its photos tab, and which of the two flips
 * by the hour and by address. Both list the newest pictures, newest first, so whichever answers is used. Each
 * photo's own page carries the post's id, publish time and full picture.
 *
 * <p>Facebook also blocks a server's IPv6 and IPv4 addresses separately, and that flips too. Java's own web client
 * can't pick one per request, so the pages and pictures are fetched with curl, over whichever got through last and
 * then the other.
 *
 * <p>It can block both for days at a time, while Cloudflare still gets the page. So when a relay is set
 * up (the Worker in relay/, with its token), the pages go through it; the pictures still come straight from
 * Facebook's picture servers, which have not blocked servers.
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

    /** What curl's -w prints to stderr after each answer: the status and where a redirect points. */
    private static final String ANSWER = "%{stderr}\n%{http_code} %{redirect_url}";

    private final String pageUrl;
    private final String userAgent;
    private final List<String> curlArgs;
    /** The relay's address and token, or empty to ask Facebook directly. */
    private final String relayUrl;
    private final String relayToken;
    /** The host whose addresses go through the relay: the page's. */
    private final String pageHost;
    /**
     * Whether only https and only Facebook's own picture servers are asked. Always so in the running app; the tests
     * turn it off to stand in for Facebook with plain local servers under made-up names.
     */
    private final boolean facebookOnly;
    /** The connection that got through last, tried first next time. */
    private volatile Family first = Family.IPV6;

    enum Family {
        IPV6("-6", "IPv6"), IPV4("-4", "IPv4");

        final String flag;
        final String label;

        Family(String flag, String label) {
            this.flag = flag;
            this.label = label;
        }
    }

    @Autowired
    public FacebookPage(@Value("${gold.facebook.page-url}") String pageUrl,
            @Value("${gold.facebook.user-agent}") String userAgent,
            @Value("${gold.facebook.relay-url:}") String relayUrl,
            @Value("${gold.facebook.relay-token:}") String relayToken) {
        this(pageUrl, userAgent, List.of(), relayUrl, relayToken, true);
    }

    /** With extra curl arguments, which the tests use to point a made-up host at local servers. */
    FacebookPage(String pageUrl, String userAgent, List<String> curlArgs) {
        this(pageUrl, userAgent, curlArgs, "", "", false);
    }

    FacebookPage(String pageUrl, String userAgent, List<String> curlArgs, String relayUrl, String relayToken) {
        this(pageUrl, userAgent, curlArgs, relayUrl, relayToken, false);
    }

    private FacebookPage(String pageUrl, String userAgent, List<String> curlArgs, String relayUrl, String relayToken,
            boolean facebookOnly) {
        this.facebookOnly = facebookOnly;
        this.pageUrl = pageUrl;
        this.userAgent = userAgent;
        this.curlArgs = curlArgs;
        // Without its token the relay refuses everything, so one without the other means asking directly.
        boolean relay = !relayUrl.isBlank() && !relayToken.isBlank();
        this.relayUrl = relay ? relayUrl : "";
        this.relayToken = relay ? relayToken : "";
        this.pageHost = URI.create(pageUrl).getHost();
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
        // The address comes out of the page, so it is only asked for when it is one of Facebook's picture servers:
        // never this server, its network or anywhere else a changed page could point.
        if (facebookOnly && !facebookPicture(imageUrl)) {
            throw new IOException("The picture's address is not one of Facebook's picture servers");
        }
        // Only formats the JDK can read: offered AVIF or WebP, the CDN sends those instead.
        byte[] body = fetch(imageUrl, "image/jpeg,image/png");
        if (body.length < 1000) {
            throw new IOException("The picture could not be downloaded (" + body.length + " bytes)");
        }
        return body;
    }

    /**
     * Whether an address is a picture on Facebook's own servers: https, the usual port, and a host under fbcdn.net
     * (scontent-..., where a photo page sends its full picture) or lookaside.fbsbx.com (what it sends to Cloudflare).
     */
    static boolean facebookPicture(String url) {
        URI uri;
        try {
            uri = new URI(url.strip());
        } catch (Exception e) {
            return false;
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(java.util.Locale.ROOT);
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && (host.endsWith(".fbcdn.net") || host.equals("lookaside.fbsbx.com"));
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
                + "\".{0,2000}?\"created_time\":(\\d{10}),\"image\":\\{\"uri\":\"(https:\\\\/\\\\/[^\"]+)\"")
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

    /** A page's HTML. */
    private String get(String url) throws IOException, InterruptedException {
        return new String(fetch(url, null), StandardCharsets.UTF_8);
    }

    /** An address's body, over the connection that got through last and, when that fails, the other one. */
    byte[] fetch(String url, String accept) throws IOException, InterruptedException {
        Family a = first;
        Family b = a == Family.IPV6 ? Family.IPV4 : Family.IPV6;
        try {
            return fetch(a, url, accept);
        } catch (IOException e) {
            try {
                byte[] body = fetch(b, url, accept);
                first = b;
                return body;
            } catch (IOException f) {
                IOException both = new IOException(a.label + ": " + e.getMessage() + "; " + b.label + ": " + f.getMessage());
                both.addSuppressed(e);
                both.addSuppressed(f);
                throw both;
            }
        }
    }

    /** Facebook moves its own addresses around, so a hop or two within www.facebook.com is followed; anywhere else,
     * such as a login page, is a failure. */
    private byte[] fetch(Family family, String url, String accept) throws IOException, InterruptedException {
        Answer res = curl(family, url, accept);
        for (int hops = 0; hops < 3 && res.status() / 100 == 3; hops++) {
            URI next = res.location().isEmpty() ? null : URI.create(res.location());
            if (next == null || !"https".equals(next.getScheme()) || !"www.facebook.com".equals(next.getHost())
                    || next.getPath().startsWith("/login")) {
                break;
            }
            res = curl(family, next.toString(), accept);
        }
        if (res.status() != 200) {
            throw new IOException("Facebook answered " + res.status()
                    + (res.location().isEmpty() ? "" : " to " + res.location()));
        }
        return res.body();
    }

    record Answer(int status, String location, byte[] body) {
    }

    /**
     * One request, redirects not followed. curl's own failures (no route, timeout) come back as exceptions. The page's
     * addresses go through the relay when there is one; it answers with Facebook's own status and redirect.
     */
    private Answer curl(Family family, String url, String accept) throws IOException, InterruptedException {
        boolean relayed = !relayUrl.isEmpty() && pageHost.equals(URI.create(url).getHost());
        List<String> cmd = new ArrayList<>(List.of("curl", family.flag, "-sS", "--connect-timeout", "10", "-m", "30",
                "-A", userAgent, "-H", "Accept-Language: en", "-w", ANSWER));
        if (accept != null) {
            cmd.addAll(List.of("-H", "Accept: " + accept));
        }
        if (facebookOnly) {
            cmd.addAll(List.of("--proto", "=https"));
        }
        if (relayed) {
            // The token goes in through stdin, so it never shows in the process list.
            cmd.addAll(List.of("-K", "-"));
        }
        cmd.addAll(curlArgs);
        cmd.addAll(List.of("--", relayed ? relayUrl + "?u=" + URLEncoder.encode(url, StandardCharsets.UTF_8) : url));
        Process p = new ProcessBuilder(cmd).start();
        try (var stdin = p.getOutputStream()) {
            if (relayed) {
                stdin.write(("header = \"X-Relay-Token: " + relayToken + "\"\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        // stderr holds a line or two, well under a pipe's buffer, so reading stdout first can't stall curl.
        byte[] body = p.getInputStream().readAllBytes();
        String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        if (!p.waitFor(40, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("curl did not finish");
        }
        if (p.exitValue() != 0) {
            throw new IOException("curl failed: " + err.lines().filter(l -> l.startsWith("curl:")).findFirst()
                    .orElse("exit " + p.exitValue()));
        }
        String[] last = err.substring(err.lastIndexOf('\n') + 1).split(" ", 2);
        return new Answer(Integer.parseInt(last[0]), last.length > 1 ? last[1] : "", body);
    }
}
