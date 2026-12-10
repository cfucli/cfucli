# cfucli

RustDesk for the terminal. One real shell that two people on different machines can both watch and type into, met through a rendezvous both ends dial outbound to — no inbound port, no VPN, no admin rights on either side. Plus a cli surface so an agent can drive the far machine with exact exit codes and separated streams.

When both ends are on the same machine it skips the relay entirely and talks over a loopback socket instead, which makes it usable as an everyday local console: a shell in a window a person can watch, driven from the command line, with the whole session recorded and queryable.

## Install

Windows, in a Command Prompt or PowerShell (curl.exe ships with Windows 10 and 11):

```
curl.exe -fLo cfucli.exe https://github.com/cfucli/cfucli/releases/latest/download/cfucli.exe
.\cfucli.exe install
```

macOS, in Terminal (`uname -m` picks Apple silicon or Intel):

```
curl -fLo /tmp/cfucli https://github.com/cfucli/cfucli/releases/latest/download/cfucli-macos-$(uname -m) && chmod +x /tmp/cfucli && /tmp/cfucli install
```

No administrator rights, and nothing to install first: on first run it fetches its jar from the release, checked against the sha256 it carries, and a Java runtime if there is none. On Windows it goes to `%LOCALAPPDATA%\Programs\cfucli`, on the PATH, with Start Menu and Desktop shortcuts; on a Mac `cfucli.app` goes to `~/Applications` and the `cfucli` command to `~/.local/bin`. Update with `cfucli update`, remove with `cfucli install --uninstall`; settings in `~/cfucli` are kept. An install of 0.4 moves itself to this layout on its next `cfucli update`.

## The pieces

Six maven modules under an aggregator. `relay` is the transport, framing, end-to-end crypto and session model — no UI, no PTY. `record` is the local recording store (append-only JSON lines, one file per session) and its query surface. `node` is the resident half: the PTY, the host and viewer sessions, and a loopback JSON protocol. `app` is the JavaFX window — host, viewer and tray manager in one exe. `cli` is picocli over the loopback protocol. `bundle` has no code: it shades the cli and the window into the one jar that ships.

One jar ships, per platform: `bundle/shade/cfucli.jar` (built for the machine you build on; `-Pwin`, `-Pmac`, `-Pmac-aarch64`, `-Plinux` for the others). With no arguments it opens the window, with any it is the command line. `cli/shade/cfucli.jar` and `app/shade/cfucli-app.jar` are still built, for working on one half without the other.

## Build

```
mvn install
```

JDK 25. pty4j comes from the JetBrains maven repository, declared in the root pom.

The launchers, `cfucli.exe` on Windows and `cfucli-macos-arm64` / `cfucli-macos-x86_64` on a Mac, are [jr](https://github.com/jarrunner/jr) with their config baked in, built by jr-maven-plugin (from Maven Central) in the opt-in `jrexe` profile. Everything builds from Maven Central and the JetBrains repository alone; `.github/workflows/build.yml` proves it on every push. A release is `release.ps1`.

```
 mvn -Djrexe verify                       an exe that runs the jar just built, in bundle/target/jr
 mvn -Djrexe -Djr.installDir=<dir> verify also copy it to <dir>, e.g. a folder on your PATH
 mvn -Djrexe -Djr.source=url verify       the release exe: it fetches its jar from this version's GitHub release (release.ps1)
```

A release exe is a single file: on first run it downloads its jar, checks it against the sha256 it carries, and finds or installs a Java 25 runtime; `cfucli -Xjr:update` later replaces it from `https://cfucli.github.io/update/cfucli.json`.

## Use it

Installed as above, the command is `cfucli`, so the examples below are what you actually type. Without it, `java -jar bundle/shade/cfucli.jar ...` is the same thing.

The window, for a person: `cfucli` with nothing after it (the desktop shortcut does exactly that), or `cfucli window` with `--host`, `--join <id> -p <password>` or `--tray` to go straight into a role.

The keys are the same in every cfucli window, and none needs a combination: F1 details of a session, F2 lock the other side out (when sharing), F3 add a person, F4 copy the invite, F5 check for updates (or install), F6 match the host's size, F7 record this screen (in a connection), F8 end or leave the session, F9 share this machine, F10 connect by session id, F11 give the function keys to the far shell and take them back (in every terminal, the one key never passed on), F12 the activity log; PgDn and PgUp move between tabs, Esc closes or hides. In an approval or any other question, F2 is yes and Esc no. Exit cfucli is the button at the foot of the tabs and the tray menu; signing in and out are buttons in Settings, Account.

Installing from a browser download instead: download `cfucli.exe` from the latest release and double-click it. The window says it is not installed, and F5 does what `cfucli install` does. Windows may warn about an unsigned download first ("More info", then "Run anyway").

A shell on this machine, in a window, driven from the cli:

```
cfucli console --node work
cfucli exec --node work "dir"
```

Share this machine's shell with someone else (both machines signed in once with `cfucli login`) — read them the id and the one-time password it prints:

```
cfucli window --host
```

Join a session someone else is sharing, then drive it and move files across:

```
cfucli join <id> -p <password> --node far
cfucli exec --node far "dir"
cfucli put config.toml C:\Users\sam\project\ --node far
cfucli get C:\Users\sam\log.txt . --node far
```

Anything longer than one line goes as a file rather than as a command string — a command reaches the far shell as a string, so your shell, this cli and the interpreter over there each get a turn at its quotes:

```
cfucli run-script build.ps1 release "with a space" --node far
```

That is put, exec and delete. The job appears in `jobs` exactly as an `exec` would, the script exit code is the command exit code, `--keep` leaves the file behind, `--shell` overrides the interpreter chosen from the extension, and when the session is on this machine nothing is staged because there is nowhere to send it.

Sign in with Google to find people instead of reading out an id and a password. Groups are joined only by an invite code someone in the group gives you; you ask a person to connect, and whichever of their machines answers first opens the session. Both machines need cfucli unlocked. The first time two machines meet this way, both stop before the session, print both key fingerprints, and ask you to type yes once they match what the other person reads to you on a call (see Security):

```
cfucli login                     opens the browser; --no-browser prints the link for a phone
cfucli group create team         then: cfucli group invite team   (prints a code like KX7-4PQ)
cfucli group join KX7-4PQ        on the other person's machine
cfucli online                    who in your groups is online
cfucli request asha@example.org  asks; on their side: cfucli requests, cfucli approve <id>
```

`cfucli guide` is the manual. `CLAUDE_CODE_USAGE.md` in this folder is the same material written for an agent.

## Moving files

`put` and `get` pick a route and say which they took and why the others were not used. Two ends on one machine share a filesystem, so nothing is transferred. When the session itself runs on a direct path between the machines (see below), files go over it. Otherwise, in order: [magic-wormhole](https://github.com/magic-wormhole/magic-wormhole) (both ends talk directly when they can; the code is passed over the session, so nobody reads one out), then a folder both machines already have mounted (`largeFileExchangeDir` in settings on both ends, for example a synced Google Drive folder; only the relative path crosses the wire and arrival is decided by SHA-256), and last the relay, only for small files: 5 MB by default, `relayFileCapMb` in settings up to 20. `--via wormhole|shared|relay|auto` forces a route. Nothing is overwritten without `--force`.

## Recording the screen

`cfucli record start` records this machine's screen to an MP4 in `Videos/cfucli` (`Movies/cfucli` on a Mac), named by the UTC time it started; `cfucli record stop` finishes the file and says where it is. In a session, `--far` asks the other side to record its own screen and `--both` records both, one file on each machine; `cfucli connect <name> --record` (and `join --record`) records both for the whole session. The other side agrees on the same terms as running a command there: not while it has locked the session or made it view only, and only when a cfucli window there can show that it is being recorded. In the window, F7 in a connection starts and stops a recording; every cfucli window shows a red REC while anything records the screen and keeps the account out of sight meanwhile. `--title` puts a title card over the first seconds and `record caption "..."` a line of words along the bottom, for tutorials.

Windows encodes with Media Foundation and macOS with AVFoundation, both H.264 that plays in any player or browser; without them cfucli uses an ffmpeg on the PATH, or writes MJPEG in AVI. Nothing extra ships with cfucli. On a Mac, the program that starts cfucli needs the Screen Recording permission.

## How the two machines meet

This version ships with the address of a shared relay (a Cloudflare Worker, [cfucli-worker](https://github.com/cfucli/cfucli-worker)) that both ends dial outbound. Both people sign in once with Google (`cfucli login`); the relay admits signed-in machines only, and each person's relay traffic counts against their own monthly allowance. A console on one machine needs no sign-in at all. Once a session is up, cfucli tries to move it onto a direct path between the two machines (same network, or through NAT by TCP or UDP hole punching), and falls back to the relay when that path drops. `status` says which path a session is on and why.

The shared relay keeps nothing you type and no record of who connected to whom; what it does keep is on the [privacy page](https://cfucli.github.io/privacy/). A signed-in person has a monthly relay allowance, shown in the app; heavy users can run their own copy of the Worker (`cfucli relay own`, and the Worker's README) and point cfucli at it with `rendezvousUrl` in `~/cfucli/settings.toml`.

### Upstash (optional)

Older setups used an Upstash Redis database as the rendezvous. It still works as a fallback: put the values from the Upstash console into `~/cfucli/settings.toml` (`REDIS_URL`, `UPSTASH_REDIS_REST_URL`, `UPSTASH_REDIS_REST_TOKEN`) and cfucli uses it when the relay does not answer, or always with `transportPreference = "NATIVE_ONLY"` or `"REST_ONLY"`.

## Upstash credentials

Windows paths in that file go in **single** quotes — `largeFileExchangeDir = 'C:\some\folder'`. In double quotes TOML treats each backslash as an escape, the file fails to parse, and every node then refuses to start.

Nothing secret is compiled into the jars, and a local session reads no credentials at all. Verified rather than assumed: the three credential fields in `Settings` carry no defaults, and a scan of both shaded jars finds the key NAMES only.

`cfucli relay` is the one-command way to see or change this, so that rotating a credential is something you can ask a person to do rather than talking them through editing TOML:

```
cfucli relay show               what is configured, masked; --reveal for the real values
cfucli relay set --from f.txt   point this machine at a rendezvous ( - reads stdin )
cfucli relay clear --yes        forget it; this machine becomes local-only
```

`set` takes a file and there is deliberately **no** option that takes a token as an argument: a secret on a command line lands in shell history and in any agent transcript of that shell, permanently, where nobody thinks to look for it. The parser is forgiving about what you paste -- console lines, a whole `settings.toml`, either quoting style, `=` or `:` -- because the input is a human copying between two windows.

### How a distributed copy gets its credentials

The distribution folder ships with `settings.toml` already filled in, and `SettingsStore` seeds the home copy from the one beside the jar on first run. So the person at the other end configures nothing. **That zip is therefore the one artifact that carries live credentials** -- it is never published, never attached to a release, and hand-carried only. `dist/` and `settings.toml` are both gitignored, the latter by name as well as by location, because the file is read from beside whatever jar is running and the next copy of it will appear somewhere nobody predicted.

The credential is shared by every machine that folder reached, so it is worth keeping the account used for distributed copies separate from the one your own machines use: then losing a laptop means rotating the field credential and re-shipping, without moving your own setup. `relay set` is what makes that re-pointing a single step at the far end.

## Security

A one-time password per session authenticates an X25519 exchange rather than being the key, so each visit has its own traffic key and a password recovered later opens nothing recorded from the relay. Frames are AES-256-GCM. The rendezvous carries routing and liveness only — never command text, never output, and never a session password.

The host prompts before admitting a viewer, refuses on silence, and can lock or restrict the remote end at any moment without ending the session. Closing the window ends it for good. Everything either side does is written to a local recording the owner of the machine can read, scrub or delete. Recording the other side's screen asks the person there every time, and refuses when no cfucli window there can ask.

### What whoever runs the relay can and cannot do

"The relay" here is the shared Cloudflare Worker (its operator, or anyone who takes over that Worker or its account), your own copy of it, or anyone holding the Upstash credentials when Upstash is the rendezvous.

- Between contacts (`cfucli connect`, a machine whose key you pinned): the relay is not trusted. The knock and its answer are sealed under the two pinned machine keys, and the session is keyed by 256 random bits inside that sealed answer, with the host's session key checked against it. The relay sees two public keys and when they talk; it cannot read, join or sit in the middle of the session. (When the other machine still runs cfucli 0.8.6, the answer carries the old one-time password instead, still sealed; see the next point for what that leaves.)
- By id and password read aloud (`cfucli host`, `cfucli join`): the password never goes through the relay, but the relay holds the host's tag made from it. Someone running the relay who is willing to spend about 280 GPU-days on one session (a few hours on a rented fleet of a thousand GPUs) could guess the 40-bit password while the session is open and put itself in the middle. Read the password over a channel you trust; a host with a window still asks before anyone is let in.
- By email or by name (`cfucli request`, `cfucli approve`): no session password and no pairing secret go through the relay; it carries the question and the approver's machine key, and the session comes from a sealed knock between the two machines. The first time two machines meet this way, the relay could hand each side a key of its own, so both sides stop before the session, print the two key fingerprints, and go on only when you type yes after comparing them with the other person on a call. Each side then pins the other as a contact. A contact pinned without that comparison (`--unverified`, for a program with nobody at a terminal) is marked NOT VERIFIED in `cfucli contact list` and on Home: it gets one session at a time and no lease or approval, and its knock prompt shows both keys, until you compare and mark it with `cfucli contact verify` or V on Home. A new key for someone already pinned (their second machine, or someone in the middle) is shown beside the pinned one and needs a person to say yes at a terminal. With cfucli 0.8.6 on the other side, nothing is joined: an older approver would send its password through the relay, so a newer requester refuses it, and an older requester is told to update.
- In every case the relay knows who is signed in, who is online to whom, and that someone asked someone (requests live two minutes); a machine's presence beat shows its contacts the machine name the person chose, if any, and their name and picture unless switched off. A machine with no contacts publishes nothing.

cfucli protects you from the relay and from the network. It does not protect you from a program already running as you on your own machine: such a program can read process memory, replace the installed cfucli, or draw a fake window. The approval windows are a seat belt against careless or misled agents, not a wall against malware. On Windows and macOS they, and cfucli's own questions, act only on keys and clicks from the keyboard and mouse, and a passphrase typed by hand lets F2 approve for up to four hours while you keep using the machine. On Linux every approval and cfucli's own yes ask the passphrase, because keys sent by other programs cannot be told from yours there.

A shared session also ends on its own: fifteen minutes idle, four hours absolute, both configurable. A channel into someone's machine that never closes itself is a backdoor whatever it was built for. A local-only console is exempt, because nothing about it is reachable from off that machine. Recordings are swept on a timer too, so a transcript is not left indefinitely as somewhere for a password to sit.
