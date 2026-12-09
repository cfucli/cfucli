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
 *  What it can still try is to hand each side a key of its own the first time two machines meet. So each side pins
 *  the other's key under the person's email or name on first use, and both are shown the two fingerprints to compare
 *  on a call; from then on a different key for the same person is refused, never re-pinned. */
final class FirstContact {

    static final String REQUEST = "request", MARK = "[k2:";
    static final Duration KNOCK_WAIT = Duration.ofSeconds(90), READ = Duration.ofSeconds(20);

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

    /** The contact already pinned with this key, or null on first use; a different key pinned for this person is refused. */
    static Contact known(ContactPins pins, String who, String key) {
        var byKey = pins.byKey(key);
        if (byKey.isPresent()) return byKey.get();
        var named = pins.byName(name(who));
        if (named.isPresent()) throw new SecurityException("the machine that answered for " + who + " has a key (" + fingerprint(key)
                + ") other than the one pinned for them (" + named.get().fingerprint() + "): someone may be in the middle, or they"
                + " use another machine. Compare keys with them on a call; if it is really theirs: cfucli contact add <name> --key <their key>");
        return null;
    }

    /** The requester's side, once the approver's card came: knock with the request id, and the join arguments of the
     *  keyed session it answers with, plus what {@link #shown} tells the person. */
    static ObjectNode visit(RelayTransport t, MachineKey me, String node, String requestId, String who, String card,
                            ContactPins pins, Duration wait) {
        var known = known(pins, who, card);
        var sent = Knock.send(t, me, card, KnockAnswer.knock(node).put(REQUEST, requestId));
        var answer = Knock.awaitReply(t, card, sent, wait);
        if (answer == null) throw new IllegalStateException(who + " said yes, but their machine did not answer within " + wait.toSeconds() + " s; ask again");
        if (!answer.path("accepted").asBoolean()) throw new IllegalStateException(who + "'s machine refused: " + answer.path("reason").asText("no reason given"));
        if (!answer.hasNonNull("pairing")) throw new IllegalStateException(who + "'s machine answered without a sealed session; not joining");
        return shown(KnockAnswer.joinArgs(answer), who, known, card, me, known == null ? pin(pins, who, card) : null);
    }

    /** The approver's side, after it answered with its card: the requester's knock carrying {@code requestId} (read from
     *  {@code cursor}, taken before the answer went out), the session {@code start} opens, answered sealed. A knock from a
     *  key other than the one pinned for this person is refused, and the right one is still waited for. */
    static ObjectNode host(RelayTransport t, MachineKey me, String cursor, String requestId, String who, ContactPins pins,
                           Duration wait, Supplier<JsonNode> start) {
        var box = Knock.mailbox(me.publicKeyText());
        var deadline = Instant.now().plus(wait);
        var from = cursor;
        String refused = null;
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
                if (k == null || !requestId.equals(k.payload().path(REQUEST).asText())) continue;
                Contact known;
                try {
                    known = known(pins, who, k.from());
                } catch (SecurityException e) {
                    refused = e.getMessage();
                    Knock.reply(t, box, k, LocalWire.obj().put("accepted", false).put("reason", "this machine has another key pinned for you"));
                    continue;
                }
                JsonNode started;
                try {
                    started = start.get();
                } catch (RuntimeException e) {
                    Knock.reply(t, box, k, LocalWire.obj().put("accepted", false).put("reason", NodeKnocks.UNANSWERABLE));
                    throw e;
                }
                Knock.reply(t, box, k, KnockAnswer.accepted(started));
                return shown(KnockAnswer.shown(started), who, known, k.from(), me, known == null ? pin(pins, who, k.from()) : null);
            }
        }
        throw new IllegalStateException(refused != null ? refused : who + " was told yes, but their machine did not come within "
                + wait.toSeconds() + " s; ask them to send the request again");
    }

    static final String NOTE = "pinned on the first connection by request; compare the fingerprint with them";

    /** Null when pinned; otherwise why not (the session goes on, only the next time is not checked). */
    static String pin(ContactPins pins, String who, String key) {
        try {
            pins.pin(name(who), key, NOTE);
            return null;
        } catch (RuntimeException e) {
            return e.getMessage();
        }
    }

    static final List<String> SHOWN = List.of("contact", "firstUse", "theirKey", "yourKey", "pinError");

    /** The fields the cli shows: which contact, and on first use the two fingerprints to compare. */
    static ObjectNode shown(ObjectNode n, String who, Contact known, String theirKey, MachineKey me, String pinError) {
        n.put("contact", known != null ? known.name() : name(who)).put("firstUse", known == null)
                .put("theirKey", fingerprint(theirKey)).put("yourKey", me.fingerprint());
        if (pinError != null) n.put("pinError", pinError);
        return n;
    }

    /** Moves the shown fields from the knock's result onto what the cli gets. */
    static ObjectNode moveShown(ObjectNode from, ObjectNode to) {
        for (var f : SHOWN) if (from.has(f)) to.set(f, from.remove(f));
        return to;
    }

    /** A contact name from an email or presence name: printable, at most 64 characters. */
    static String name(String who) {
        var n = who.strip().replaceAll("\\p{Cntrl}", "");
        return n.length() > 64 ? n.substring(0, 64) : n.isEmpty() ? "contact" : n;
    }

    static String fingerprint(String key) {
        return MachineKey.fingerprint(Base64.getDecoder().decode(key));
    }
}
