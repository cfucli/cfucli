package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;

/** Contacts connecting without a code. The door: while the vault is unlocked, one blocking read on
 *  this machine's mailbox ({@link Knock}); a knock from a pinned key is let in when a lease or a
 *  standing approval covers it, or when the person at this machine says yes. A node with no window
 *  has nobody to ask, so there only an approval granted beforehand lets a contact in. The other
 *  half is {@link #connect}: knock on a contact's machine, wait for the sealed answer, join. */
final class NodeKnocks implements AutoCloseable {

    static final Duration BLOCK = Duration.ofSeconds(20), RETRY = Duration.ofSeconds(15), AGAIN = Duration.ofSeconds(2), WAIT = Duration.ofMinutes(2);

    final NodeService service;
    volatile AnsweredKnocks answered;
    volatile Thread door;
    volatile boolean closed;

    NodeKnocks(NodeService service) {
        this.service = service;
    }

    /** Shared by every node of this home through run/, read when first needed. */
    AnsweredKnocks answered() {
        var a = answered;
        if (a == null) answered = a = AnsweredKnocks.inRun();
        return a;
    }

    /** Called once the vault is open; a second call does nothing. */
    synchronized void open() {
        if (door != null || closed) return;
        openedAt = System.nanoTime();
        door = Thread.ofVirtual().name("knock door").start(this::watch);
    }

    static final Duration LINK_WAIT = Duration.ofSeconds(10);
    volatile long openedAt = System.nanoTime();

    /** The window that will ask, waiting a moment for it. A window links a few seconds after it is let in, and the door
     *  opens with the vault, before that: a knock already waiting was read in that gap and refused, "no cfucli window is
     *  linked to ask" (1 runner run in 3, 2026-12-08). While a trusted window is alive, or the vault opened just now, the
     *  knock waits for the link; the knocker waits two minutes anyway. */
    Approver linkedSoon() {
        var gate = service.gate;
        var deadline = System.nanoTime() + LINK_WAIT.toNanos();
        var w = gate.linked();
        while (w == null && System.nanoTime() < deadline && !closed
                && (!gate.windows.live().isEmpty() || System.nanoTime() - openedAt < LINK_WAIT.toNanos())) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            w = gate.linked();
        }
        return w;
    }

    final Object answering = new Object();
    FileChannel doorChannel;
    FileLock doorLock;

    /** One door per machine. Every node of this home (the main one, and the one inside each window the Home screen
     *  starts) listened on the same mailbox and answered every knock, so a contact was let in by two nodes at once
     *  and one of them hosted a session nobody joined: a second "connection" in the window (2026-12-09). The first
     *  node to ask holds the door; the others look again every few seconds, so one takes over when the holder ends. */
    synchronized boolean holdsDoor() {
        if (doorLock != null && doorLock.isValid()) return true;
        try {
            var ch = FileChannel.open(cfucli.relay.Home.subdir("run").resolve("door.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            var lock = ch.tryLock();
            if (lock != null) {
                doorChannel = ch;
                doorLock = lock;
                return true;
            }
            ch.close();
        } catch (OverlappingFileLockException | IOException e) {
            // held by another node, here or in another process
        }
        return false;
    }

    synchronized void giveUpDoor() {
        try {
            if (doorLock != null) doorLock.release();
            if (doorChannel != null) doorChannel.close();
        } catch (IOException ignored) {
        }
        doorLock = null;
        doorChannel = null;
    }

    void watch() {
        var from = "0-0";
        var failures = 0;
        while (!closed) {
            try {
                var v = service.vault.require();
                // With no contacts the door stays silent (audit L5): no beat, no answer, so a card someone kept from
                // before does not tell them this machine is online. A visitor hears "not listening ... has not added
                // anyone yet". A connect request reads the mailbox itself (FirstContact), not through this door.
                if (v.data().contacts().isEmpty() || !holdsDoor()) {
                    Thread.sleep(RETRY);
                    continue;
                }
                var key = v.machineKey();
                var box = Knock.mailbox(key.publicKeyText());
                var t = service.relay();
                // Presence for the contacts who look: a beat per loop, except on Upstash, where every
                // command is counted against a small daily allowance.
                if (!service.relayIsUpstash()) Knock.beat(t, box, profile());
                for (var rec : t.read(Knock.knocks(box), from, 20, BLOCK)) {
                    from = rec.id();
                    var k = Knock.open(key, rec.payload());
                    if (k != null && answered().first(k.id())) Thread.ofVirtual().name("knock " + k.id()).start(() -> answer(t, box, v, k));
                }
                failures = 0;
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                if (closed) return;
                // A dropped socket is ordinary: back at once, so a knock is not left waiting.
                var wait = failures++ < 3 ? AGAIN : RETRY;
                System.err.println("[node] knock door: " + e.getMessage() + " - again in " + wait.toSeconds() + "s");
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }

    final KnockQueue queue = new KnockQueue();

    /** A knock read from the mailbox. Dead ones (their visitor stopped waiting) are never shown or answered, and one
     *  question at a time is asked per visitor; its answer goes to their newest live knock (D13). */
    void answer(RelayTransport t, String box, Vault v, Knock.Opened k) {
        // a knock that follows a connect request: the approve call waiting for it answers, in whichever node it runs
        if (k.payload().has(FirstContact.REQUEST)) return;
        if (!KnockQueue.alive(k, Instant.now())) {
            System.err.println("[node] knock " + k.id() + " read after its visitor stopped waiting: not shown");
            return;
        }
        if (Contacts.byKey(v.data(), k.from()).isEmpty()) {
            reply(t, box, k, LocalWire.obj().put("accepted", false).put("reason", "this machine has not pinned your key"));
            return;
        }
        if (!queue.offer(k, Instant.now())) return;
        try {
            while (true) {
                var latest = queue.newest(k.from(), Instant.now());
                if (latest != null) serve(t, box, v, latest);
                if (queue.finish(k.from(), Instant.now())) return;
            }
        } catch (RuntimeException e) {
            queue.finish(k.from(), Instant.now().plus(Knock.TTL));
            throw e;
        }
    }

    /** Asks about one knock (the visitor's newest), then answers the visitor's newest live knock with what was decided. */
    void serve(RelayTransport t, String box, Vault v, Knock.Opened k) {
        try {
            var contact = Contacts.byKey(v.data(), k.from()).orElse(null);
            if (contact == null) {
                reply(t, box, k, LocalWire.obj().put("accepted", false).put("reason", "this machine has not pinned your key"));
                queue.answered(k);
                return;
            }
            var node = k.payload().path("node").asText("?");
            // Pinned on a first meeting by request and never compared (audit N3): no approval covers it, the prompt says so
            // with both keys, and only this one visit can be given (keep() keeps nothing for it).
            var verified = ContactTrust.verified(v.data(), k.from());
            var why = verified ? "contact " + contact.name() + " (" + contact.fingerprint() + ", node " + node + ") wants to connect"
                    : unverifiedWhy(contact, v.machineKey().fingerprint(), node);
            var covered = verified && Approvals.covering(v.data(), k.from(), Instant.now()).isPresent();
            var own = service.consent != ConsentGate.PASSWORD_IS_CONSENT;
            var window = covered || own ? service.gate.linked() : linkedSoon();
            var interactive = own || window != null;
            // the question closes when the visitor stops waiting, so nobody answers a knock that is over
            var limit = Duration.between(Instant.now(), KnockQueue.deadline(k.payload()));
            if (limit.compareTo(PROMPT) > 0) limit = PROMPT;
            var askedAt = System.nanoTime();
            var grant = covered ? Grant.ONCE : own ? service.consent.decide(contact.name(), why, !verified, limit)
                    : window != null ? window.knock(contact.name(), why, !verified, limit) : Grant.DENY;
            var timedOut = !covered && Duration.ofNanos(System.nanoTime() - askedAt).compareTo(limit.minusSeconds(1)) >= 0;
            if (!verified && grant.allowed() && grant != Grant.ONCE) {
                if (grant.passphrase() != null) Arrays.fill(grant.passphrase(), '\0');
                grant = Grant.ONCE;
            }
            // The answer is for the visitor's newest live knock: the one asked about, or one they sent while it was asked.
            var to = queue.newest(k.from(), Instant.now());
            if (to == null) {
                System.err.println("[node] " + why + ": " + (grant.allowed() ? "approved" : "not approved") + ", but they had stopped waiting"
                        + (grant.allowed() ? keep(v, contact, grant) : "") + "; no session started");
                queue.answered(k);
                return;
            }
            // timed out on an older knock while a newer one waits: ask again about the newer one
            if (!grant.allowed() && timedOut && to != k) return;
            if (!grant.allowed()) {
                System.err.println("[node] " + why + ": refused (" + (interactive ? "declined" : "no cfucli window is linked to ask") + ")");
                reply(t, box, to, LocalWire.obj().put("accepted", false).put("reason", interactive
                        ? "declined" : "not approved there; they can grant you a lease: cfucli approvals grant"));
                queue.answered(to);
                return;
            }
            System.err.println("[node] " + why + ": let in (" + (covered ? "approval on file" : "approved now") + keep(v, contact, grant) + ")");
            JsonNode started;
            synchronized (answering) {
                if (service.endHostFor(to.from())) System.err.println("[node] ended the earlier session opened for " + contact.name() + ": they came back");
                else if (service.endIdleHost()) System.err.println("[node] ended the idle session this node was hosting, for " + contact.name());
                started = service.startHost(LocalWire.obj(), ConsentGate.PASSWORD_IS_CONSENT, contact.hideIp(), KnockAnswer.keyedVisitor(to.payload()), to.from());
            }
            reply(t, box, to, KnockAnswer.accepted(started));
            queue.answered(to);
        } catch (RuntimeException e) {
            // what went wrong here is this machine's business: the visitor hears a fixed reason (audit L9)
            System.err.println("[node] knock " + k.id() + " could not be answered: " + e.getMessage());
            reply(t, box, k, LocalWire.obj().put("accepted", false).put("reason", UNANSWERABLE));
            queue.answered(k);
        }
    }

    /** The longest a knock question stays open (FxConsentGate's own limit). */
    static final Duration PROMPT = Duration.ofMinutes(2);

    static void reply(RelayTransport t, String box, Knock.Opened k, JsonNode answer) {
        try {
            Knock.reply(t, box, k, answer);
        } catch (RuntimeException e) {
            System.err.println("[node] could not answer knock " + k.id() + ": " + e.getMessage());
        }
    }

    static final String UNANSWERABLE = "their cfucli could not start a session just now; try again in a minute";

    /** The knock prompt's words for a contact never compared: both keys, so the person can compare them on a call first. */
    static String unverifiedWhy(Contact contact, String yourKey, String node) {
        return "NOT VERIFIED: " + contact.name() + " was pinned on a first meeting by email or name and the keys were never compared."
                + " Compare on a call before letting them in: their machine " + contact.fingerprint() + ", this machine " + yourKey
                + " (node " + node + "). Only this one visit can be allowed until you mark them verified on Home.";
    }

    /** Keeps a lease or a standing yes given in the window. A standing one needs the right
     *  passphrase; typed wrong, this visit is still let in but nothing is kept. */
    static String keep(Vault v, Contact contact, Grant g) {
        try {
            if (g.standing()) {
                v.require(g.passphrase());
                v.change(d -> Approvals.grant(d, contact.publicKey(), g.lease()));
                return ", for " + g.lease().toDays() + " days";
            }
            if (g.lease() != null) {
                v.change(d -> Approvals.grant(d, contact.publicKey(), g.lease()));
                return ", for " + g.lease().toHours() + "h";
            }
            return "";
        } catch (SecurityException e) {
            return ", this visit only: the passphrase was wrong";
        } finally {
            if (g.passphrase() != null) Arrays.fill(g.passphrase(), '\0');
        }
    }

    /** What this door says about itself to the contacts who look: a label for the machine (a code name is
     *  fine), and, unless switched off in the settings, the person's name and Google picture. */
    Map<String, String> profile() {
        var p = new LinkedHashMap<String, String>();
        // only a name the person chose: the computer's own name is not published to whoever holds the card (audit L5)
        var label = service.settings.machineLabel();
        if (label != null && !label.isBlank()) p.put("label", label.strip());
        if (!Boolean.FALSE.equals(service.settings.shareProfile())) {
            var name = service.settings.identityName();
            if (name != null && !name.isBlank()) p.put("name", name.strip());
            var acct = service.directory.account();
            if (acct != null && acct.picture() != null) p.put("picture", acct.picture());
        }
        return p;
    }

    final Map<String, Object[]> seen = new ConcurrentHashMap<>();

    static final Duration PEEK_WAIT = Duration.ofSeconds(30);

    /** Which contacts are online and what they say about themselves:
     *  {"people": {"Ben": {"online": true, "label": "build-box", "name": "Ben", "picture": "https://..."}}}.
     *  A name is missing when it cannot be told (Upstash carries no presence). Cached for 20 s, so a
     *  window asking every few seconds costs the relay almost nothing. */
    JsonNode presence() {
        var v = service.vault.require();
        var out = LocalWire.obj();
        var people = out.putObject("people");
        if (service.relayIsUpstash()) return out;
        var now = System.currentTimeMillis();
        var looks = new LinkedHashMap<Contact, CompletableFuture<Map<String, String>>>();
        RelayTransport t = null;
        try {
            for (var c : v.data().contacts()) {
                var hit = seen.get(c.publicKey());
                if (hit != null && now - (Long) hit[0] <= 20_000) continue;
                if (t == null) t = service.relay();
                var tt = t;
                var before = hit;
                // One look per contact at the same time, each on its own and each bounded: a relay that sits
                // on the question must not hold up, or hide, the others. What was known last time is shown
                // when a look fails, and a person never seen yet is left out until the relay answers. The
                // answers land in the cache even when this call has already given up waiting.
                looks.put(c, CompletableFuture.supplyAsync(() -> {
                    var peeked = Bounded.call(PEEK_WAIT, () -> Knock.peek(tt, c.publicKey()));
                    if (peeked.isPresent()) seen.put(c.publicKey(), new Object[] {System.currentTimeMillis(), peeked.get()});
                    else if (before != null) seen.put(c.publicKey(), new Object[] {System.currentTimeMillis() - 15_000, before[1]});
                    return peeked.orElse(Map.of());
                }, Executors.newVirtualThreadPerTaskExecutor()));
            }
        } catch (RuntimeException e) {
            // no relay: nothing can be told, the window shows them as unknown
        }
        var deadline = System.nanoTime() + LOOK_WAIT.toNanos();
        for (var f : looks.values()) {
            try {
                f.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException | TimeoutException e) {
                // this one stays unknown for now
            }
        }
        for (var c : v.data().contacts()) {
            var hit = seen.get(c.publicKey());
            if (hit == null) continue;
            @SuppressWarnings("unchecked") var beat = (Map<String, String>) hit[1];
            var o = people.putObject(c.name()).put("online", !beat.isEmpty());
            for (var k : List.of("label", "name", "picture")) if (beat.get(k) != null) o.put(k, beat.get(k));
        }
        return out;
    }

    /** How long a presence call waits for the slowest contact; shorter than the window's own wait. */
    static final Duration LOOK_WAIT = Duration.ofSeconds(4);

    /** The visitor's side: the contact's own hide-ip setting applies unless this call says otherwise. */
    JsonNode connect(JsonNode a) {
        var v = service.vault.require();
        var contact = Contacts.get(v.data(), Wire.str(a, "name", ""));
        var choice = TransportFactory.meeting(service.settings);
        JsonNode answer;
        String why = null;
        try {
            var wait = Duration.ofMillis(Wire.l(a, "waitMs", WAIT.toMillis()));
            var sent = Knock.send(choice.transport(), v.machineKey(), contact.publicKey(), KnockAnswer.knock(service.node, wait));
            answer = Knock.awaitReply(choice.transport(), contact.publicKey(), sent, wait);
            if (answer == null) why = silence(choice.transport(), contact);
        } finally {
            choice.transport().close();
        }
        if (answer == null) throw new IllegalStateException(why);
        if (!answer.path("accepted").asBoolean()) throw new IllegalStateException(contact.name() + " said no: " + answer.path("reason").asText());
        var join = KnockAnswer.joinArgs(answer);
        if (a.hasNonNull("hideIp")) join.set("hideIp", a.get("hideIp"));
        if (a.hasNonNull("label")) join.set("label", a.get("label"));
        return service.join(join, contact.hideIp());
    }

    /** Why nothing came back, as far as the relay can tell: their door beats while it listens. */
    static String silence(RelayTransport t, Contact c) {
        var name = c.name();
        try {
            if (t.name().equals("cloudflare") && Knock.peek(t, c.publicKey()).isEmpty()) {
                return name + " is not listening: their cfucli is closed, locked or not signed in, has no contacts (or removed you), "
                        + "or they have a new key (ask for their card again). Their key here: " + c.fingerprint();
            }
            // a fresh door beat says the door listened lately, not that anybody saw a prompt (video agent's D5)
            return name + "'s cfucli was online in the last minute but did not answer: it may have been locked or closed since,"
                    + " it may no longer know your key, or nobody answered on their screen";
        } catch (RuntimeException e) {
            return name + " did not answer, and the relay could not say whether they are online: " + e.getMessage();
        }
    }

    @Override
    public void close() {
        closed = true;
        giveUpDoor();
        var d = door;
        if (d != null) d.interrupt();
    }
}
