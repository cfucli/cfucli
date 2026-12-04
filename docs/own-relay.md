# Run your own cfucli relay

Most cfucli connections need no relay at all: the two computers connect directly, or through a hole punched in their routers. The relay is only for the connections where neither works. The cfucli relay is shared by everyone who signs in, so each person gets a monthly share of it, and `cfucli relay usage` shows yours.

If you relay a lot, run your own copy of the relay on your own Cloudflare account. The free plan is enough, the whole quota is yours, and it costs nothing. It takes about ten minutes.

## What you need

- A free Cloudflare account: https://dash.cloudflare.com/sign-up
- Node.js 20 or newer: https://nodejs.org
- git

## Steps

1. Get the relay's code:

   ```
   git clone https://github.com/cfucli/cfucli-worker
   cd cfucli-worker
   npm install
   ```

2. Sign in to Cloudflare from the command line. A browser window opens; allow it.

   ```
   npx wrangler login
   ```

3. Choose a relay key: a long random string, at least 16 characters. It keeps other people off your relay. Store it:

   ```
   npx wrangler secret put RELAY_KEY
   ```

   Paste the key when it asks. On Windows PowerShell, this makes a good key: `[guid]::NewGuid().ToString("N")`.

4. Deploy:

   ```
   npx wrangler deploy
   ```

   It prints your relay's address, for example `https://cfucli-relay.yourname.workers.dev`.

5. Tell cfucli about it. This is the one setting, the address with your key added:

   ```
   cfucli relay own "https://cfucli-relay.yourname.workers.dev/?key=YOUR_KEY"
   ```

   Do the same on the other computers you connect between, so both ends meet at your relay. Restart a running node to pick it up: `cfucli node stop`.

## Check it

```
cfucli relay own        # shows which relay is set, with the key hidden
cfucli relay show       # every relay setting
```

## Undo

```
cfucli relay own --clear
```

## Good to know

- Your relay is yours: cfucli's maintainers cannot see it, and it keeps no record of who connected or what crossed it. The data is encrypted end to end before it reaches any relay.
- Cloudflare's free plan allows 100,000 Durable Object requests a day. With cfucli's 1 MiB relay messages that is roughly 1.5 TiB of relayed data a day, far more than one person uses.
- `cfucli relay policy own` makes cfucli use only your relay and never the shared one. `cfucli relay policy none` turns relaying off: direct and hole-punched connections only.
- Updating later: `git pull` then `npx wrangler deploy` in the same folder.
