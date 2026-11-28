# Gold

https://gold.example.test — the official Jordanian gold prices at a glance. The prices are public; your own
purchases sit behind the fleet's login.

The page follows one karat (24K, 21K or 18K, 21K at first) and one side (buy, what you pay a shop, or sell, what a
shop pays you; the Syndicate's picture names them the other way round, from the shop's side); two switches above the price choose them. The
choice is kept on the device. The big number, its changes and the chart follow it; the other side shows beside
it and in the chart's hover.

## Locket

A second tab, Locket (the treasure chest in the top bar; the rising arrow is Prices), holds the gold you own Swiping the page sideways moves between the two. Signed in, it lists the gold you bought (tap one to correct it in the form) (grams, karat, what you paid in all, the day) and shows what it would
sell for now: grams × the newest sell price for that karat (what a shop pays you per gram, 78.500 for 21K, say),
against what you paid. Signed out, it shows only a card that leads to the login (`/mine`, which returns to `/#locket`).

Only the page, its icons, `/api/prices` and `/api/image/**` are public (`osmosis.auth.public-paths`, and
`@PublicEndpoint` on the price handlers); the login wall from `auth-core` covers everything else, purchases
included. Reading purchases needs `gold:view`, adding or deleting them `gold:edit` (the owner holds both). A
signed-in guest without either sees the Locket's sign-in card, which leads to a "no access" page.

## Where the prices come from

The Jewelers Syndicate (نقابة أصحاب محلات تجارة وصياغة الحلي والمجوهرات) announces prices only as a picture
on its Facebook page, https://www.facebook.com/jjsjo/, several times a day. Its own website's price table is
out of date, and news sites copy the picture late, so neither is used.

- **Checking.** Facebook's pages are fetched the way a search engine sees them (no login). Since 2026-10-26
  Facebook sends search engines to the login on the page itself or on its photos tab, and which one flips by the
  hour and by address, so Gold reads the newest pictures from whichever answers (photos tab first), then
  opens only an unseen picture's own page, which gives the post's exact publish time and the full picture.
  Since 2026-10-30 Facebook sends the VPS to its login over both IPv4 and IPv6 but still shows the page to
  Cloudflare, so the pages are fetched through Gold's own Cloudflare Worker (`relay/facebook-relay.js`)
  . It only fetches www.facebook.com and only for requests carrying the token in
  `a secrets file`; without that file Gold asks Facebook directly. Pictures come straight from
  Facebook's picture servers. Around the Syndicate's usual posting times (10:00 and 17:00 Amman time) Gold asks every 5 minutes until
  that post is in, so a new price shows within minutes; otherwise every 2 hours, day and night, and always every 2 hours
  after a failed check (`gold.check.*` in `application.yml`). The last try is kept in the database, so a deploy or a
  restart keeps that pace instead of asking again at once.
  A previously-read picture's prices are filled in again whenever the reader learns an older design.
- **Reading the picture.** `read/` reads the date, time and the sell and buy prices for 24K, 21K and 18K by
  matching the digits against the picture's own font. It refuses rather than guesses: a picture it cannot read
  is kept, shown as a link, and not used for prices.
- **Keeping.** Every post is stored in the VPS's PostgreSQL (database `gold`) with its picture in `data/images/`, so each
  price can be checked against the original.

## Older posts

Drop `posts.json` (`[{photoId, postId?, createdAt, imageFile}]`, `createdAt` in Unix seconds) and the
pictures in `data/import/images/` into `data/import/`, then restart. Known posts are skipped and the file is
renamed `posts.json.done`.

## API

- `GET /api/prices` — `{now, lastCheck, status, latest, history}`; `status` is `checking-failed` after two
  missed checks (5 hours) without a good one; the last good check is kept in the database, so a restart remembers it. Each post: `{id, postedAt, stampedAt, url, image, k24, k21, k18}` with
  `{buy, sell}` in dinars per gram, from your side: `buy` is what you pay a shop, `sell` what a shop pays you.
- `GET /api/image/{id}` — the Syndicate's picture for a post.
- Behind the login: `GET /api/purchases` → `{purchases:[{id, boughtOn, karat, grams, paid}]}`, newest first;
  `POST /api/purchases` with `{boughtOn?, karat, grams, paid}` (`karat` is `k24`, `k21` or `k18`, `paid` the
  total in dinars), `PUT /api/purchases/{id}` with the same body to correct one in place, and
  `DELETE /api/purchases/{id}`, all answering with the whole list; `GET /api/csrf` for the
  token the changes need.

## Running

Ports 8310 (app) and 8311 (health), and 8315/8316 for the second copy a deploy starts, all on 127.0.0.1 behind Caddy. Build with
`./gradlew clean build --parallel`; releases are built on the VPS runner and deployed by Deploy (deploy.example.test).
