package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A knock is readable by the host alone, cannot claim a sender whose private key it lacks, and only
 *  the host's answer is accepted. */
class KnockTest {

    static MachineKey key() {
        return MachineKey.of(VaultData.fresh());
    }

    /** Every other call fails, as on a link that keeps dropping: the knock and its answer still arrive. */
    @Test
    void aDroppedConnectionDoesNotLoseTheKnockOrItsAnswer() {
        var real = new LocalTransport(new LocalStore(), false, "test");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var flaky = (RelayTransport) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {RelayTransport.class},
                (proxy, method, args) -> {
                    if (calls.getAndIncrement() % 2 == 0) throw new IllegalStateException("closed by the relay (1006)");
                    return method.invoke(real, args);
                });
        var host = key();
        var sent = Knock.send(flaky, key(), host.publicKeyText(), LocalWire.obj());
        var box = Knock.mailbox(host.publicKeyText());
        var k = Knock.open(host, real.read(Knock.knocks(box), "0-0", 10, Duration.ZERO).getFirst().payload());
        Knock.reply(flaky, box, k, LocalWire.obj().put("accepted", true));
        var answer = Knock.awaitReply(flaky, host.publicKeyText(), sent, Duration.ofSeconds(10));
        assertNotNull(answer);
        assertTrue(answer.path("accepted").asBoolean());
    }

    @Test
    void anOldBeatIsNotOnline() {
        var now = System.currentTimeMillis();
        assertTrue(Knock.fresh(Map.of("at", Long.toString(now - 30_000)), now));
        assertFalse(Knock.fresh(Map.of("at", Long.toString(now - 600_000)), now));
        assertFalse(Knock.fresh(Map.of(), now));
    }

    @Test
    void roundTripAndForgeries() {
        var t = new LocalTransport(new LocalStore(), false, "test");
        var host = key();
        var visitor = key();
        var stranger = key();
        var box = Knock.mailbox(host.publicKeyText());
        assertTrue(box.matches("k[0-9a-f]{32}"));

        var sent = Knock.send(t, visitor, host.publicKeyText(), LocalWire.obj().put("node", "laptop"));
        var recs = t.read(Knock.knocks(box), "0-0", 10, Duration.ZERO);
        assertEquals(1, recs.size());
        assertNull(Knock.open(stranger, recs.getFirst().payload()), "nobody but the host reads it");
        var k = Knock.open(host, recs.getFirst().payload());
        assertNotNull(k);
        assertEquals(visitor.publicKeyText(), k.from());
        assertEquals("laptop", k.payload().path("node").asText());

        // A stranger claims to be the visitor: the box was sealed with the stranger's key, so it does not open.
        Knock.send(t, stranger, host.publicKeyText(), LocalWire.obj());
        var recs2 = t.read(Knock.knocks(box), recs.getFirst().id(), 10, Duration.ZERO);
        var raw = (com.fasterxml.jackson.databind.node.ObjectNode) LocalWire.parse(new String(recs2.getFirst().payload(), StandardCharsets.UTF_8));
        raw.put("from", visitor.publicKeyText());
        assertNull(Knock.open(host, raw.toString().getBytes(StandardCharsets.UTF_8)));

        // A stranger answering in the host's place is ignored; the host's own answer is taken.
        var fake = new Knock.Opened(k.id(), k.from(), k.payload(), Vault.random(32));
        Knock.reply(t, box, fake, LocalWire.obj().put("accepted", true));
        Knock.reply(t, box, k, LocalWire.obj().put("accepted", true).put("sessionId", "123456789"));
        var answer = Knock.awaitReply(t, host.publicKeyText(), sent, Duration.ofSeconds(2));
        assertNotNull(answer);
        assertEquals("123456789", answer.path("sessionId").asText());
    }
}
