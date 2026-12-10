package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.*;

/** Connecting to a person found by sign-in (email, through the directory) or by name (Upstash presence), with nothing
 *  that opens the session passing through the rendezvous (audit H5).
 *  <p>
 *  The rendezvous carries the question and, as the answer, only the approver's machine key (its "card"). The requester
 *  then knocks on that key with its own machine key and the request id, sealed as between contacts ({@link Knock}),
 *  and the approver answers that knock with a keyed session ({@link KnockAnswer}). Whoever runs the rendezvous sees
 *  two public keys and never a password or a pairing secret.
 *  <p>
 *  What it can still try is to hand each side a key of its own the first time two machines meet. So before that first
 *  session each person is shown both fingerprints to compare on a call; a contact pinned without that comparison is
 *  kept as not verified (audit N3), and a new key for someone already pinned is shown beside the old one and decided by
 *  a person. A key compared and verified once goes through without asking again. */
final class FirstContact {

    static final String REQUEST = "request", MARK = "[k2:";
    /** The approver waits this long for the knock (the requester may be comparing keys first), the requester as long for
     *  its answer (the approver may be comparing). */
    static final Duration KNOCK_WAIT = Duration.ofMinutes(4), READ = Duration.ofSeconds(20);

    /** What a cfucli 0.8.6 requester prints as the reason it was declined; a newer one reads the key after it. With the
     *  key it stays within the 200 characters the directory keeps of a reason. */
    static final String UPDATE = "cfucli 0.8.7 or newer is needed on your side: it connects without sending a password"
            + " through the relay. Run cfucli update, then ask again.";

    static final byte[] X509_X25519 = HexFormat.of().parseHex("302a300506032b656e032100");

    private FirstContact() {}

    /** The approver's answer through the rendezvous: the words for an older cfucli, then this machine's key. */
    static String cardReason(MachineKey me) {
        var raw = me.publicKey();
        return UPDATE + " " + MARK + Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOfRange(raw, raw.length - 32, raw.length)) + "]";
    }

    /** The key in an answer, in the form contacts keep it (base64 X.509); empty when the answer carries none. */
    static Optional<String> card(String reason) {
        if (reason == null) return Optional.empty();
        var at = reason.lastIndexOf(MARK);
        var end = reason.lastIndexOf(']');
        if (at < 0 || end < at) return Optional.empty();
        try {
            var raw = Base64.getUrlDecoder().decode(reason.substring(at + MARK.length(), end));
            if (raw.length != 32) return Optional.empty();
            var x509 = Arrays.copyOf(X509_X25519, X509_X25519.length + 32);
            System.arraycopy(raw, 0, x509, X509_X25519.length, 32);
            KeyExchange.decode(x509);
            return Optional.of(Base64.getEncoder().encodeToString(x509));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Said when the other side is cfucli 0.8.6 or older: it answered with a session password, through the relay. */
    static String olderPeer(String who) {
        return who + " answered with an older cfucli, which sends the session password through the relay, where whoever runs"
                + " it could read it; not joining. Ask them to update (cfucli update) and to end the session it started"
                + " (cfucli end), then ask again. Or exchange machine keys once (cfucli vault key, cfucli contact add) and use cfucli connect.";
    }

    /** The key that answered for {@code who}, against the pinned contacts. */
    static Pinned check(ContactPins pins, String who, String key) {
        var byKey = pins.byKey(key);
        if (byKey.isPresent()) return new Pinned(pins.verified(key) ? PinState.VERIFIED : PinState.UNVERIFIED, byKey.get());
        var named = pins.byName(name(who));
        return named.isPresent() ? new Pinned(PinState.OTHER, named.get()) : new Pinned(PinState.FIRST, null);
    }

    /** What the person compares before the session starts (audit N3): the key that answered, their own, and for another
     *  machine of a known person the key pinned for them so far. */
    static ObjectNode compare(String who, Pinned p, String theirKey, MachineKey me) {
        var n = Wire.obj().put("compare", true).put("who", who).put("state", p.state().word())
                .put("theirKey", fingerprint(theirKey)).put("yourKey", me.fingerprint());
        if (p.contact() != null) n.put("pinnedAs", p.contact().name()).put("pinnedKey", p.contact().fingerprint());
        return n;
    }

    /** Whether going on without a person comparing is allowed: never for a new key of someone already pinned (OTHER). */
    static void mayGoOnUnverified(Pinned p, String who) {
        if (p.state() == PinState.OTHER) throw new SecurityException("a machine with a new key answered for " + who + " (" + p.contact().name()
                + " is pinned with another key): a person has to compare the keys with them first, in a terminal");
    }

    /** The requester's knock, with the request id; the join arguments of the keyed session it is answered with. */
    static ObjectNode knock(RelayTransport t, MachineKey me, String node, String requestId, String who, String card, Duration wait) {
        var sent = Knock.send(t, me, card, KnockAnswer.knock(node).put(REQUEST, requestId));
        var answer = Knock.awaitReply(t, card, sent, wait);
        if (answer == null) throw new IllegalStateException(who + " said yes, but their machine did not answer within " + wait.toSeconds() + " s; ask again");
        if (!answer.path("accepted").asBoolean()) throw new IllegalStateException(who + "'s machine refused: " + answer.path("reason").asText("no reason given"));
        if (!answer.hasNonNull("pairing")) throw new IllegalStateException(who + "'s machine answered without a sealed session; not joining");
        return KnockAnswer.joinArgs(answer);
    }

    /** The approver's side, after it answered with its card: the first knock carrying {@code requestId} (read from
     *  {@code cursor}, taken before the answer went out), not answered yet; null when none came in time. */
    static ArrivedKnock awaitKnock(RelayTransport t, MachineKey me, String cursor, String requestId, String who, ContactPins pins, Duration wait) {
        var box = Knock.mailbox(me.publicKeyText());
        var deadline = Instant.now().plus(wait);
        var from = cursor;
        while (Instant.now().isBefore(deadline)) {
            var left = Duration.between(Instant.now(), deadline);
            List<StreamRecord> records;
            try {
                records = t.read(Knock.knocks(box), from, 20, left.compareTo(READ) > 0 ? READ : left);
            } catch (RuntimeException e) {
                HostSession.sleep(Duration.ofSeconds(1));
                continue;
            }
            for (var rec : records) {
                from = rec.id();
                var k = Knock.open(me, rec.payload());
                if (k != null && requestId.equals(k.payload().path(REQUEST).asText())) return new ArrivedKnock(t, box, k, check(pins, who, k.from()));
            }
        }
        return null;
    }

    /** Starts the session and answers the knock with it, sealed; what the approver's cli may see of it. */
    static ObjectNode open(ArrivedKnock a, Supplier<JsonNode> start) {
        JsonNode started;
        try {
            started = start.get();
        } catch (RuntimeException e) {
            refuse(a, NodeKnocks.UNANSWERABLE);
            throw e;
        }
        Knock.reply(a.transport(), a.box(), a.knock(), KnockAnswer.accepted(started));
        return KnockAnswer.shown(started);
    }

    static void refuse(ArrivedKnock a, String reason) {
        Knock.reply(a.transport(), a.box(), a.knock(), LocalWire.obj().put("accepted", false).put("reason", reason));
    }

    static final String NOTE = "pinned on a first meeting by request; marked verified only once the fingerprint is compared with them";

    /** After the session's answer: keeps what the person decided. {@code compared}: they compared the fingerprints and
     *  they matched, so the contact is verified; otherwise a new contact is pinned as not verified. */
    static ObjectNode settle(ContactPins pins, String who, Pinned p, String key, boolean compared, MachineKey me, ObjectNode out) {
        String contact;
        String pinError = null;
        switch (p.state()) {
            case VERIFIED -> contact = p.contact().name();
            case UNVERIFIED -> {
                contact = p.contact().name();
                if (compared) pinError = quietly(() -> pins.verify(key));
            }
            default -> {
                contact = pins.freeName(name(who));
                pinError = quietly(() -> pins.pin(contact, key, NOTE, compared));
            }
        }
        out.put("contact", contact).put("firstUse", p.state() == PinState.FIRST || p.state() == PinState.OTHER)
                .put("verified", p.state() == PinState.VERIFIED || compared && pinError == null)
                .put("theirKey", fingerprint(key)).put("yourKey", me.fingerprint());
        if (pinError != null) out.put("pinError", pinError);
        return out;
    }

    static String quietly(Runnable r) {
        try {
            r.run();
            return null;
        } catch (RuntimeException e) {
            return e.getMessage();
        }
    }

    static final List<String> SHOWN = List.of("contact", "firstUse", "verified", "theirKey", "yourKey", "pinError");

    /** Moves the shown fields from one result onto what the cli gets. */
    static ObjectNode moveShown(ObjectNode from, ObjectNode to) {
        for (var f : SHOWN) if (from.has(f)) to.set(f, from.remove(f));
        return to;
    }

    /** A contact name from an email or presence name, which the other side chose: printable, at most 64 characters, no
     *  quote or backslash, not starting with a dash (Contacts.plainName, re-audit 2 R2-4). */
    static String name(String who) {
        var n = who.replaceAll("[\\p{Cntrl}\"\\\\]", "").strip().replaceFirst("^-+", "").strip();
        return n.length() > 64 ? n.substring(0, 64) : n.isEmpty() ? "contact" : n;
    }

    static String fingerprint(String key) {
        return MachineKey.fingerprint(Base64.getDecoder().decode(key));
    }
}
