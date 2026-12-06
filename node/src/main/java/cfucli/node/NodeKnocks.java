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

    static final Duration BLOCK = Duration.ofSeconds(20), RETRY = Duration.ofSeconds(15), WAIT = Duration.ofMinutes(2);

    final NodeService service;
    final Set<String> answered = ConcurrentHashMap.newKeySet();
    volatile Thread door;
    volatile boolean closed;

    NodeKnocks(NodeService service) {
        this.service = service;
    }

    /** Called once the vault is open; a second call does nothing. */
    synchronized void open() {
        if (door != null || closed) return;
        door = Thread.ofVirtual().name("knock door").start(this::watch);
    }

    void watch() {
        var from = "0-0";
        while (!closed) {
            try {
                var v = service.vault.require();
                if (v.data().contacts().isEmpty()) {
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
                    if (k != null && answered.add(k.id())) Thread.ofVirtual().name("knock " + k.id()).start(() -> answer(t, box, v, k));
                }
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                if (closed) return;
                System.err.println("[node] knock door: " + e.getMessage() + " - again in " + RETRY.toSeconds() + "s");
                try {
                    Thread.sleep(RETRY);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }

    void answer(RelayTransport t, String box, Vault v, Knock.Opened k) {
        var reply = LocalWire.obj();
        try {
            var contact = Contacts.byKey(v.data(), k.from()).orElse(null);
            if (contact == null) {
                Knock.reply(t, box, k, reply.put("accepted", false).put("reason", "this machine has not pinned your key"));
                return;
            }
            var node = k.payload().path("node").asText("?");
            var why = "contact " + contact.name() + " (" + contact.fingerprint() + ", node " + node + ") wants to connect";
            var covered = Approvals.covering(v.data(), k.from(), Instant.now()).isPresent();
            var interactive = service.consent != ConsentGate.PASSWORD_IS_CONSENT;
            var grant = covered ? Grant.ONCE : interactive ? service.consent.decide(contact.name(), why) : Grant.DENY;
            if (!grant.allowed()) {
                Knock.reply(t, box, k, reply.put("accepted", false).put("reason", interactive
                        ? "declined" : "not approved there; they can grant you a lease: cfucli approvals grant"));
                return;
            }
            System.err.println("[node] " + why + ": let in (" + (covered ? "approval on file" : "approved now") + keep(v, contact, grant) + ")");
            if (service.endHostFor(k.from())) System.err.println("[node] ended the earlier session opened for " + contact.name() + ": they came back");
            else if (service.endIdleHost()) System.err.println("[node] ended the idle session this node was hosting, for " + contact.name());
            var started = service.startHost(LocalWire.obj(), ConsentGate.PASSWORD_IS_CONSENT, contact.hideIp());
            service.hostContact = k.from();
            Knock.reply(t, box, k, reply.put("accepted", true).put("sessionId", started.path("sessionId").asText())
                    .put("password", started.path("password").asText()));
        } catch (RuntimeException e) {
            try {
                Knock.reply(t, box, k, reply.put("accepted", false).put("reason", e.getMessage()));
            } catch (RuntimeException ignored) {
            }
        }
    }

    /** Keeps a lease or a standing yes given in the window. A standing one needs the right
     *  passphrase; typed wrong, this visit is still let in but nothing is kept. */
    static String keep(Vault v, Contact contact, Grant g) {
        try {
            if (g.standing()) {
                v.require(g.passphrase());
                v.update(Approvals.grant(v.data(), contact.publicKey(), null));
                return ", standing until revoked";
            }
            if (g.lease() != null) {
                v.update(Approvals.grant(v.data(), contact.publicKey(), g.lease()));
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
        var label = service.settings.machineLabel();
        p.put("label", label == null || label.isBlank() ? computerName() : label.strip());
        if (!Boolean.FALSE.equals(service.settings.shareProfile())) {
            var name = service.settings.identityName();
            if (name != null && !name.isBlank()) p.put("name", name.strip());
            var acct = service.directory.account();
            if (acct != null && acct.picture() != null) p.put("picture", acct.picture());
        }
        return p;
    }

    static String computerName() {
        var n = System.getenv(System.getProperty("os.name").toLowerCase().contains("win") ? "COMPUTERNAME" : "HOSTNAME");
        return n == null || n.isBlank() ? "computer" : n.toLowerCase();
    }

    final Map<String, Object[]> seen = new ConcurrentHashMap<>();

    static final Duration PEEK_WAIT = Duration.ofSeconds(3);

    /** Which contacts are online and what they say about themselves:
     *  {"people": {"Ben": {"online": true, "label": "build-box", "name": "Ben", "picture": "https://..."}}}.
     *  A name is missing when it cannot be told (Upstash carries no presence). Cached for 20 s, so a
     *  window asking every few seconds costs the relay almost nothing. */
    JsonNode presence() {
        var v = service.vault.require();
        var out = LocalWire.obj();
        var people = out.putObject("people");
        var t = (RelayTransport) null;
        try {
            for (var c : v.data().contacts()) {
                var hit = seen.get(c.publicKey());
                if (hit == null || System.currentTimeMillis() - (Long) hit[0] > 20_000) {
                    if (t == null) t = service.relay();
                    if (service.relayIsUpstash()) return out;
                    // A relay that sits on the question must not hold the answer: what was known last
                    // time is shown, and a person never seen yet is left out until the relay answers.
                    var relay = t;
                    var peeked = Bounded.call(PEEK_WAIT, () -> Knock.peek(relay, c.publicKey()));
                    if (peeked.isPresent()) hit = new Object[] {System.currentTimeMillis(), peeked.get()};
                    else if (hit == null) continue;
                    else hit = new Object[] {System.currentTimeMillis() - 15_000, hit[1]};
                    seen.put(c.publicKey(), hit);
                }
                @SuppressWarnings("unchecked") var beat = (Map<String, String>) hit[1];
                var o = people.putObject(c.name()).put("online", !beat.isEmpty());
                for (var k : List.of("label", "name", "picture")) if (beat.get(k) != null) o.put(k, beat.get(k));
            }
        } catch (RuntimeException e) {
            // a relay that does not answer: nothing can be told, the window shows them as unknown
        }
        return out;
    }

    /** The visitor's side: the contact's own hide-ip setting applies unless this call says otherwise. */
    JsonNode connect(JsonNode a) {
        var v = service.vault.require();
        var contact = Contacts.get(v.data(), Wire.str(a, "name", ""));
        var choice = TransportFactory.open(service.settings);
        JsonNode answer;
        try {
            var sent = Knock.send(choice.transport(), v.machineKey(), contact.publicKey(), LocalWire.obj().put("node", service.node));
            answer = Knock.awaitReply(choice.transport(), contact.publicKey(), sent, Duration.ofMillis(Wire.l(a, "waitMs", WAIT.toMillis())));
        } finally {
            choice.transport().close();
        }
        if (answer == null) throw new IllegalStateException(contact.name() + " did not answer: offline, locked, or nobody there to approve");
        if (!answer.path("accepted").asBoolean()) throw new IllegalStateException(contact.name() + " said no: " + answer.path("reason").asText());
        var join = Wire.obj().put("sessionId", answer.path("sessionId").asText()).put("password", answer.path("password").asText());
        if (a.hasNonNull("hideIp")) join.set("hideIp", a.get("hideIp"));
        return service.join(join, contact.hideIp());
    }

    @Override
    public void close() {
        closed = true;
        var d = door;
        if (d != null) d.interrupt();
    }
}
