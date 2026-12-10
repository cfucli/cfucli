package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** A contact asking to connect, without a code. Each machine has one mailbox on the relay, named
 *  from its public key ({@link #mailbox}); a visitor appends a knock there and waits for the sealed
 *  answer on a stream of its own.
 *  <p>
 *  The seal (the Noise "IK" shape, by hand): the visitor makes an ephemeral key e; both ends compute
 *  DH(e, host) and DH(visitor, host) and derive the keys from the two. So only the host can read a
 *  knock (it needs the host's private key), only a holder of the visitor's pinned private key could
 *  have written one, and only the real host can write an answer the visitor accepts. The relay sees
 *  the visitor's public key and the mailbox, never what they say. A knock older than {@link #TTL}
 *  is ignored, and the host remembers the ids it answered, so a recorded knock cannot be replayed. */
public final class Knock {

    public static final Duration TTL = Duration.ofMinutes(5);
    static final Duration PATIENCE = Duration.ofSeconds(45), PAUSE = Duration.ofSeconds(1);
    static final byte[] SALT = "cfucli/knock/v1".getBytes(StandardCharsets.UTF_8);
    static final String KNOCKS = "knock";

    public record Opened(String id, String from, ObjectNode payload, byte[] replyKey) {}

    /** The host's mailbox: a relay session of its own, so the Worker needs nothing new. */
    public static String mailbox(String hostPublicKey) {
        var h = Hkdf.derive(Base64.getDecoder().decode(hostPublicKey), SALT, "mailbox".getBytes(StandardCharsets.UTF_8), 16);
        return "k" + HexFormat.of().formatHex(h);
    }

    public static String knocks(String mailbox) {
        return Channels.NS + ":x:" + mailbox + ":" + KNOCKS;
    }

    /** How long a heartbeat counts: the door beats every 20 s or so. */
    public static final Duration PRESENCE_TTL = Duration.ofSeconds(75);

    static String presenceKey(String mailbox) {
        return Channels.NS + ":x:" + mailbox + ":presence";
    }

    /** The door says "here": a small record that expires by itself, so a machine that stops, sleeps or
     *  loses its network is no longer shown online after a minute. */
    public static void beat(RelayTransport t, String mailbox, Map<String, String> profile) {
        var m = new java.util.LinkedHashMap<String, String>(profile);
        m.put("at", Long.toString(System.currentTimeMillis()));
        t.putMeta(presenceKey(mailbox), m, PRESENCE_TTL);
    }

    /** The last heartbeat of that machine's door, with whatever it says about itself (label, name, picture);
     *  empty when it has not beaten lately, that is, when it is offline. */
    public static Map<String, String> peek(RelayTransport t, String hostPublicKey) {
        var beat = t.getMeta(presenceKey(mailbox(hostPublicKey)));
        return fresh(beat, System.currentTimeMillis()) ? beat : Map.of();
    }

    /** The Cloudflare relay keeps this record past its lifetime, so its own time is read too. The margin
     *  is for two clocks that disagree. */
    static final Duration BEAT_STALE = Duration.ofMinutes(3);

    static boolean fresh(Map<String, String> beat, long now) {
        try {
            return !beat.isEmpty() && Math.abs(now - Long.parseLong(beat.get("at"))) < BEAT_STALE.toMillis();
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static String replies(String mailbox, String id) {
        return Channels.NS + ":x:" + mailbox + ":r" + id;
    }

    /** Sends a knock; returns its id and the key its answer will be sealed with. */
    public static Map.Entry<String, byte[]> send(RelayTransport t, MachineKey me, String hostPublicKey, ObjectNode payload) {
        var id = HexFormat.of().formatHex(Vault.random(12));
        var e = KeyExchange.newKeyPair();
        var host = KeyExchange.decode(Base64.getDecoder().decode(hostPublicKey));
        var secret = concat(KeyExchange.agree(e.getPrivate(), host), KeyExchange.agree(me.keyPair().getPrivate(), host));
        var enc = Base64.getEncoder();
        var from = me.publicKeyText();
        var eph = enc.encodeToString(KeyExchange.encode(e.getPublic()));
        if (!payload.has("at")) payload.put("at", Instant.now().toEpochMilli());
        var rec = LocalWire.obj().put("id", id).put("from", from).put("eph", eph)
                .put("box", seal(key(secret, id, "knock"), aad(id, from, eph), bytes(payload)));
        append(t, knocks(mailbox(hostPublicKey)), bytes(rec), 200);
        return Map.entry(id, key(secret, id, "reply"));
    }

    /** Null for anything that is not a fresh, well-sealed knock for this host. */
    public static Opened open(MachineKey host, byte[] record) {
        try {
            var r = LocalWire.parse(new String(record, StandardCharsets.UTF_8));
            var id = r.path("id").asText();
            var from = r.path("from").asText();
            var eph = r.path("eph").asText();
            var dec = Base64.getDecoder();
            var priv = host.keyPair().getPrivate();
            var secret = concat(KeyExchange.agree(priv, KeyExchange.decode(dec.decode(eph))), KeyExchange.agree(priv, KeyExchange.decode(dec.decode(from))));
            var payload = (ObjectNode) LocalWire.parse(new String(unseal(key(secret, id, "knock"), aad(id, from, eph), r.path("box").asText()), StandardCharsets.UTF_8));
            var at = Instant.ofEpochMilli(payload.path("at").asLong());
            if (Duration.between(at, Instant.now()).abs().compareTo(TTL) > 0) return null;
            return new Opened(id, from, payload, key(secret, id, "reply"));
        } catch (RuntimeException | GeneralSecurityException e) {
            return null;
        }
    }

    public static void reply(RelayTransport t, String mailbox, Opened k, JsonNode answer) {
        append(t, replies(mailbox, k.id()), bytes(LocalWire.obj().put("box", seal(k.replyKey(), k.id().getBytes(StandardCharsets.UTF_8), bytes(answer)))), 10);
    }

    /** Through a dropped connection. A knock or an answer that lands twice does no harm: the host knows
     *  the ids it answered, and the visitor takes the first answer it can open. */
    static void append(RelayTransport t, String stream, byte[] record, long maxLen) {
        var deadline = Instant.now().plus(PATIENCE);
        while (true) {
            try {
                t.append(stream, record, maxLen);
                return;
            } catch (RuntimeException e) {
                if (Instant.now().isAfter(deadline) || !pause()) throw e;
            }
        }
    }

    static boolean pause() {
        try {
            Thread.sleep(PAUSE);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** The host's sealed answer, or null when none came in time (or it was not the real host's). */
    public static JsonNode awaitReply(RelayTransport t, String hostPublicKey, Map.Entry<String, byte[]> sent, Duration timeout) {
        var stream = replies(mailbox(hostPublicKey), sent.getKey());
        var deadline = Instant.now().plus(timeout);
        var from = "0-0";
        while (Instant.now().isBefore(deadline)) {
            var left = Duration.between(Instant.now(), deadline);
            List<StreamRecord> records;
            try {
                records = t.read(stream, from, 10, left.compareTo(Duration.ofSeconds(20)) > 0 ? Duration.ofSeconds(20) : left);
            } catch (RuntimeException e) {
                if (!pause()) return null;
                continue;
            }
            for (var rec : records) {
                from = rec.id();
                try {
                    var box = LocalWire.parse(new String(rec.payload(), StandardCharsets.UTF_8)).path("box").asText();
                    var answer = LocalWire.parse(new String(unseal(sent.getValue(), sent.getKey().getBytes(StandardCharsets.UTF_8), box), StandardCharsets.UTF_8));
                    try {
                        t.delete(stream);
                    } catch (RuntimeException leftToExpire) {
                    }
                    return answer;
                } catch (RuntimeException | GeneralSecurityException ignored) {
                }
            }
        }
        return null;
    }

    static byte[] key(byte[] secret, String id, String what) {
        return Hkdf.derive(secret, (new String(SALT, StandardCharsets.UTF_8) + id).getBytes(StandardCharsets.UTF_8), what.getBytes(StandardCharsets.UTF_8), 32);
    }

    static byte[] aad(String id, String from, String eph) {
        return (id + "|" + from + "|" + eph).getBytes(StandardCharsets.UTF_8);
    }

    static String seal(byte[] key, byte[] aad, byte[] plain) {
        try {
            var nonce = Vault.random(12);
            var c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            c.updateAAD(aad);
            return Base64.getEncoder().encodeToString(concat(nonce, c.doFinal(plain)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] unseal(byte[] key, byte[] aad, String box) throws GeneralSecurityException {
        var b = Base64.getDecoder().decode(box);
        var c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, b, 0, 12));
        c.updateAAD(aad);
        return c.doFinal(b, 12, b.length - 12);
    }

    static byte[] bytes(JsonNode n) {
        return n.toString().getBytes(StandardCharsets.UTF_8);
    }

    static byte[] concat(byte[] a, byte[] b) {
        var r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private Knock() {}
}
