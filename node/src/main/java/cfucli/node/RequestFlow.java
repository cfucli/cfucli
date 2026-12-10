package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.*;

/** The part of a connect request by email or name that follows the rendezvous, the same whether the question went
 *  through the directory or Upstash ({@link FirstContact} has the protocol).
 *  <p>
 *  A key pinned and verified before goes through at once. Any other key (a first meeting, a contact never compared, or a
 *  new key for someone already pinned) stops before the session starts: the cli gets both fingerprints and a ticket,
 *  the person compares them with the other person on a call, and answers with the ticket (audit N3). A call may say
 *  {@code unverified} to go on without comparing (a first meeting only); the contact is then kept as not verified. */
final class RequestFlow {

    final NodeService svc;
    final Pending pending = new Pending();

    RequestFlow(NodeService svc) {
        this.svc = svc;
    }

    JsonNode resume(JsonNode a) {
        return pending.resume(Wire.str(a, "ticket", ""), a);
    }

    /** The requester's side, once the approver's card came. */
    JsonNode afterCard(String requestId, String who, String card, JsonNode a) {
        var v = svc.vault.require();
        var me = v.machineKey();
        var pins = ContactPins.of(v);
        var p = FirstContact.check(pins, who, card);
        Function<Boolean, JsonNode> go = compared -> {
            var joinArgs = FirstContact.knock(svc.relay(), me, svc.node, requestId, who, card, FirstContact.KNOCK_WAIT);
            var shown = FirstContact.settle(pins, who, p, card, compared, me, Wire.obj());
            var joined = svc.join(joinArgs);
            return joined instanceof ObjectNode o ? o.setAll(shown) : joined;
        };
        if (p.state() == PinState.VERIFIED) return go.apply(false);
        if (Wire.bool(a, "unverified", false)) {
            FirstContact.mayGoOnUnverified(p, who);
            return go.apply(false);
        }
        var ticket = pending.hold(r -> decided(r, go, p, who, () -> {}, svc.vault::changing), () -> {});
        return FirstContact.compare(who, p, card, me).put("ticket", ticket).put("side", "request");
    }

    /** The approver's side, once its card went out ({@code cursor} was taken before that). */
    JsonNode afterCardSent(RelayTransport t, MachineKey me, String cursor, String requestId, String who, JsonNode a, ContactPins pins) {
        var hostArgs = DirectoryVerbs.hostArgs(a);
        var arrived = FirstContact.awaitKnock(t, me, cursor, requestId, who, pins, FirstContact.KNOCK_WAIT);
        if (arrived == null) throw new IllegalStateException(who + " was told yes, but their machine did not come within "
                + FirstContact.KNOCK_WAIT.toMinutes() + " minutes; ask them to send the request again");
        var p = arrived.pinned();
        Function<Boolean, JsonNode> go = compared -> {
            var session = FirstContact.open(arrived, () -> svc.startHost(hostArgs, svc.consent, null, true));
            svc.hostContact = arrived.from();
            var out = FirstContact.settle(pins, who, p, arrived.from(), compared, me, Wire.obj().put("approved", true).put("requesterIdentity", who));
            return out.set("session", session);
        };
        if (p.state() == PinState.VERIFIED) return go.apply(false);
        if (Wire.bool(a, "unverified", false)) {
            try {
                FirstContact.mayGoOnUnverified(p, who);
            } catch (SecurityException e) {
                FirstContact.refuse(arrived, "this machine has another key pinned for you; they have to compare yours with you first");
                throw e;
            }
            return go.apply(false);
        }
        var ticket = pending.hold(r -> decided(r, go, p, who, () -> FirstContact.refuse(arrived, "they did not confirm your machine's key"), svc.vault::changing),
                () -> FirstContact.refuse(arrived, "nobody confirmed your machine's key there in time"));
        return FirstContact.compare(who, p, arrived.from(), me).put("ticket", ticket).put("side", "approve");
    }

    /** The person's answer to a ticket: {@code confirmed} (compared, they match), {@code unverified} (go on without
     *  comparing, a first meeting only), or neither (stop). Confirming makes a VERIFIED contact, so it needs the
     *  passphrase as {@code cfucli contact verify} does (re-audit 2, R2-3): a program holding an approval must not mark
     *  a key compared that nobody compared. */
    static JsonNode decided(JsonNode r, Function<Boolean, JsonNode> go, Pinned p, String who, Runnable stop, Consumer<JsonNode> proved) {
        if (Wire.bool(r, "confirmed", false)) {
            try {
                proved.accept(r);
            } catch (RuntimeException e) {
                stop.run();
                throw new SecurityException("confirming that the keys match needs your passphrase, as cfucli contact verify does ("
                        + e.getMessage() + "); nothing was started with " + who, e);
            }
            return go.apply(true);
        }
        if (Wire.bool(r, "unverified", false)) {
            try {
                FirstContact.mayGoOnUnverified(p, who);
            } catch (SecurityException e) {
                stop.run();
                throw e;
            }
            return go.apply(false);
        }
        stop.run();
        return Wire.obj().put("stopped", true).put("who", who);
    }
}
