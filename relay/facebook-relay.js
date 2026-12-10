// Gold's relay to Facebook, run as a Cloudflare Worker. Facebook may send a server to its login page but shows
// the Syndicate's page to requests from Cloudflare, so Gold can fetch the page through here. Only Gold can use it:
// every request must carry the token Gold has as GOLD_RELAY_TOKEN (the Worker's TOKEN secret), and only
// www.facebook.com is fetched. Redirects come back as they are, for Gold to judge.
//
// Deploy: PUT accounts/<account>/workers/scripts/<worker name> with this file as the main module and TOKEN as a
// secret_text binding, then give Gold the Worker's address as GOLD_RELAY_URL.
export default {
  async fetch(req, env) {
    if (!env.TOKEN || req.headers.get("X-Relay-Token") !== env.TOKEN) {
      return new Response("Forbidden", { status: 403 });
    }
    let target;
    try {
      target = new URL(new URL(req.url).searchParams.get("u"));
    } catch {
      return new Response("No address to fetch", { status: 400 });
    }
    if (target.protocol !== "https:" || target.hostname !== "www.facebook.com") {
      return new Response("Only www.facebook.com", { status: 400 });
    }
    const headers = {};
    for (const h of ["User-Agent", "Accept", "Accept-Language"]) {
      if (req.headers.has(h)) headers[h] = req.headers.get(h);
    }
    const res = await fetch(target, { headers, redirect: "manual" });
    const out = new Headers();
    for (const h of ["Content-Type", "Location"]) {
      if (res.headers.has(h)) out.set(h, res.headers.get(h));
    }
    return new Response(res.body, { status: res.status, headers: out });
  },
};
