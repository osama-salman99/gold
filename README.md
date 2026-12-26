# Gold

The official Jordanian gold prices at a glance, at `gold.<your domain>`. The prices are public; your own
purchases sit behind the sign-in of [auth-core](https://github.com/<owner>/auth-core).

The page follows one karat (24K, 21K or 18K, 21K at first) and one side (buy, what you pay a shop, or sell, what a
shop pays you; the Syndicate's picture names them the other way round, from the shop's side); two switches above the price choose them. The
choice is kept on the device. The big number, its changes and the chart follow it; the other side shows beside
it and in the chart's hover.

## What it does

- Shows the newest official buy and sell price per gram for 24K, 21K and 18K, how it changed, and a chart of the past.
- Checks the Jewelers Syndicate's posts by itself and reads the prices from its pictures, keeping each picture as proof.
- Locket (signed in): the gold you bought and what it would sell for today.
- A small public price API.

## How it works

A Spring Boot service (Java 25) with a plain web page. Posts and purchases are kept in PostgreSQL, the
pictures as files in `data/`. Facebook's pages are fetched with `curl`, directly or through an optional
Cloudflare Worker; the prices are read from the picture by the code in `read/`, with no outside service.
Purchases are walled by the sign-in service (osmosis-auth). The parts below explain each step.

## Locket

A second tab, Locket (the treasure chest in the top bar; the rising arrow is Prices), holds the gold you own. Swiping the page sideways moves between the two. Signed in, it lists the gold you bought (tap one to correct it in the form) (grams, karat, what you paid in all, the day) and shows what it would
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

- **Checking.** Facebook's pages are fetched the way a search engine sees them (no login). Facebook sometimes
  sends search engines to the login on the page itself or on its photos tab, and which one flips by the
  hour and by address, so Gold reads the newest pictures from whichever answers (photos tab first), then
  opens only an unseen picture's own page, which gives the post's exact publish time and the full picture.
  Facebook can send a server to its login over both IPv4 and IPv6 for days while still showing the page to
  Cloudflare, so the pages can go through a Cloudflare Worker (`relay/facebook-relay.js`, deploy steps at its top).
  It only fetches www.facebook.com and only for requests carrying its token; without `GOLD_RELAY_URL` Gold asks
  Facebook directly. Pictures come straight from
  Facebook's picture servers. Around the Syndicate's usual posting times (10:00 and 17:00 Amman time) Gold asks every 5 minutes until
  that post is in, so a new price shows within minutes; otherwise every 2 hours, day and night, and always every 2 hours
  after a failed check (`gold.check.*` in `application.yml`). The last try is kept in the database, so a deploy or a
  restart keeps that pace instead of asking again at once.
  A previously-read picture's prices are filled in again whenever the reader learns an older design.
- **Reading the picture.** `read/` reads the date, time and the sell and buy prices for 24K, 21K and 18K by
  matching the digits against the picture's own font. It refuses rather than guesses: a picture it cannot read
  is kept, shown as a link, and not used for prices.
- **Keeping.** Every post is stored in PostgreSQL (database `gold`) with its picture in `data/images/`, so each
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
  `DELETE /api/purchases/{id}` (off the list, but the row stays stored with `deleted_at`), all answering with the whole list; `GET /api/csrf` for the
  token the changes need.

## Running

Java 25 and Spring Boot 4, with auth-core and version-core as submodules
(`git clone --recurse-submodules`), and `curl` on the server. Build with `./gradlew clean build --parallel`;
tests use an in-memory database. To start it, give it a PostgreSQL database and the settings below, then run
`java -jar build/libs/gold-1.0.0.jar` from the folder that should hold `data/`. The prices work without signing in;
the Locket needs osmosis-auth running too (its README shows how to run the sign-in and the apps on one machine).

Settings, as environment variables:

| Setting | What it is |
|---|---|
| `BASE_DOMAIN` | Your domain; the sign-in page is `auth.<domain>` |
| `GOLD_DB_URL` | PostgreSQL address (default `jdbc:postgresql://localhost:5432/gold`) |
| `GOLD_DB_USER`, `GOLD_DB_PASSWORD` | Its login (user default `gold`) |
| `GOLD_RELAY_URL`, `GOLD_RELAY_TOKEN` | Optional: the Facebook relay Worker and its token |
| `GOLD_DATA_DIR` | Where pictures are kept (default `data`, relative to the working folder) |
| `OSMOSIS_AUTH_URL` | Optional: where the sign-in page is, when not at `https://auth.<domain>/` |

How often Gold checks (`gold.check.*`: the day's hours, the intervals, the usual posting times and the
5-minute watch around them) is set in `application.yml`; each can be overridden the same way
(`GOLD_CHECK_POSTS_AT`, for example).

The app listens on 127.0.0.1:8310 with its health check on 8311; put a web server with TLS in front.
Pushes to `master` build a release.

## Licence

MIT, see LICENSE.
