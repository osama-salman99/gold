# Gold

https://gold.example.test — the official Jordanian gold prices at a glance. Public, no login.

The page follows one karat (24K, 21K or 18K, 21K at first) and one side (sell, what shops charge, or buy, what
shops pay); two switches above the price choose them, and tapping another karat's row switches to it. The
choice is kept on the device. The big number, its changes and the chart follow it; the other side shows beside
it and in the chart's hover.

## Where the prices come from

The Jewelers Syndicate (نقابة أصحاب محلات تجارة وصياغة الحلي والمجوهرات) announces prices only as a picture
on its Facebook page, https://www.facebook.com/jjsjo/, several times a day. Its own website's price table is
out of date, and news sites copy the picture late, so neither is used.

- **Checking.** Facebook's pages are fetched the way a search engine sees them (no login). Since 2026-10-26
  Facebook sends search engines to the login on the page itself or on its photos tab, and which one flips by the
  hour and by address, so Gold reads the newest pictures from whichever answers (photos tab first), then
  opens only an unseen picture's own page, which gives the post's exact publish time and the full picture.
  Every 2 minutes from 07:00 to 23:00 Amman time, every 15 minutes at night (`gold.check.*` in `application.yml`).
  A previously-read picture's prices are filled in again whenever the reader learns an older design.
- **Reading the picture.** `read/` reads the date, time and the sell and buy prices for 24K, 21K and 18K by
  matching the digits against the picture's own font. It refuses rather than guesses: a picture it cannot read
  is kept, shown as a link, and not used for prices.
- **Keeping.** Every post is stored with its picture in `data/` (H2 database plus `data/images/`), so each
  price can be checked against the original.
- **Telling.** A new 21K price is pushed to every phone that turned notifications on (Web Push, no third
  party). Nothing is sent when a post repeats the previous price.

## Older posts

Drop `posts.json` (`[{photoId, postId?, createdAt, imageFile}]`, `createdAt` in Unix seconds) and the
pictures in `data/import/images/` into `data/import/`, then restart. Known posts are skipped and the file is
renamed `posts.json.done`.

## API

- `GET /api/prices` — `{now, lastCheck, status, latest, history}`; `status` is `checking-failed` after 30
  minutes without a successful check. Each post: `{id, postedAt, stampedAt, url, image, k24, k21, k18}` with
  `{sell, buy}` in dinars per gram.
- `GET /api/image/{id}` — the Syndicate's picture for a post.
- `GET /api/push/key`, `PUT /api/push/subscription` — notifications, as in Care.

## Running

Ports 8310 (app) and 8311 (health), both on 127.0.0.1 behind Caddy. Build with
`./gradlew clean build --parallel`; releases are built on the VPS runner and deployed by vps-health.
