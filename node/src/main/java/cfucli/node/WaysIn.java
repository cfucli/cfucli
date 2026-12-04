package cfucli.node;

import module java.base;
import cfucli.relay.WarrenEnd;
import cfucli.warren.p2p.*;

import static cfucli.warren.p2p.Route.*;
import static cfucli.warren.p2p.Transport.*;

/** One line for the status bar: each way the two ends can reach each other and what it is doing
 *  now - in use, worked, failed, not tried - and what the Windows firewall lets in. Built from
 *  warren's record of every attempt, so it says what actually happened rather than what should. */
public final class WaysIn {

    public static String describe(WarrenEnd end, boolean onRelay, FirewallFacts fw) {
        var parts = new ArrayList<String>();
        var attempts = end == null ? List.<Attempt>of()
                : end.dilation().races().stream().flatMap(r -> r.attempts().stream()).toList();
        var inUse = end != null && end.connected() ? end.dilation().via() : null;
        parts.add("direct: " + state(attempts, inUse, a -> a.via().transport() == TCP && a.via().route() != PUNCHED && a.via().route() != RELAY));
        parts.add("TCP punch: " + state(attempts, inUse, a -> a.via().transport() == TCP && a.via().route() == PUNCHED));
        parts.add("UDP punch: " + state(attempts, inUse, a -> a.via().transport() == QUIC && a.via().route() == PUNCHED));
        parts.add("relay: " + (onRelay ? "in use (the session's own)" : state(attempts, inUse, a -> a.via().route() == RELAY)));
        if (fw != null && fw.error() == null) parts.add(firewall(fw));
        var usage = RelayUsageCheck.line();
        if (usage != null) parts.add(usage);
        return String.join("  ·  ", parts);
    }

    static String state(List<Attempt> attempts, Via inUse, Predicate<Attempt> way) {
        if (inUse != null && attempts.stream().anyMatch(a -> inUse.equals(a.via()) && way.test(a))) return "in use";
        var mine = attempts.stream().filter(a -> a.via() != null && way.test(a)).toList();
        if (mine.isEmpty()) return "not tried";
        if (mine.stream().anyMatch(a -> a.outcome() == Outcome.WON || a.outcome() == Outcome.UPGRADED
                                        || a.outcome() == Outcome.WORKED_BUT_LOST)) return "worked";
        if (mine.stream().anyMatch(a -> a.outcome() == Outcome.TRYING)) return "trying";
        return "failed";
    }

    static String firewall(FirewallFacts fw) {
        if (!fw.blocksSomething() && !fw.willAsk()) return "Windows firewall (" + fw.network() + "): lets cfucli in";
        return "Windows firewall (" + fw.network() + "): TCP in " + fw.tcp() + ", UDP in " + fw.udp();
    }

    private WaysIn() {}
}
