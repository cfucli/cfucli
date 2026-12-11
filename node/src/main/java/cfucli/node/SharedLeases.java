package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import cfucli.relay.Home;
import cfucli.relay.Vault;
import leasegate.core.LeaseEngine;
import leasegate.core.win.PeerIdentity;
import leasegate.core.access.ProcessTree;

/** A lease one node of this home gave is honoured by every node of it (2026-12-09). Leases lived in each node's memory,
 *  so an agent the human had trusted asked again, with the passphrase, for every other node it touched: the background
 *  node, the node of each connection made from Home (a new one after every reconnect), each spawned window's node.
 *  <p>
 *  Each node writes its grants to run/leases-&lt;node&gt;.json, every entry sealed with an HMAC under a key derived from
 *  the vault's own key, so only a process holding the open vault can write one that a node accepts; anything else in
 *  those files is ignored. A grant covers what it covered where it was given: the same anchor process (pid and start
 *  time) in the caller's chain, the same program unless it was a trust, a tier that covers the call, and not past its
 *  end. It outlives the node that gave it (a reconnect keeps the agent's trust) until it ends, its anchor exits, or it
 *  is taken back (SharedLeaseState): withdrawn by id, or cleared, in any node. */
final class SharedLeases {

    static final String PREFIX = "leases-", SUFFIX = ".json";

    static Path file(String node) {
        return Home.subdir("run").resolve(PREFIX + node + SUFFIX);
    }

    /** Writes this node's live grants, keeping what this node's file already held from an earlier run of it. With no
     *  valid state a new one is started (a fresh random epoch). The epoch the grants were sealed under, or empty. */
    static OptionalLong publish(String node, LeaseEngine<CfuScope> engine, Vault vault) {
        if (vault == null) return OptionalLong.empty();
        try {
            var key = key(vault);
            var st = SharedLeaseState.current(key);
            var out = Wire.obj();
            var list = out.putArray("grants");
            var mine = new HashSet<String>();
            for (var g : engine.activeGrants()) {
                mine.add(g.id());
                if (st.revoked.contains(g.id())) continue;
                var e = list.addObject().put("id", g.id()).put("epoch", st.epoch).put("tier", g.scope().tier().name())
                        .put("client", g.clientImagePath()).put("anchorPid", g.anchorPid())
                        .put("anchorStart", g.anchorStartInstant().toString()).put("anchor", g.anchorImagePath())
                        .put("detail", Objects.toString(g.scope().detail(), "")).put("expiresAt", g.expiresAt().toString());
                e.put("mac", mac(key, entryText(node, e)));
            }
            for (var e : current(key, st, List.of(file(node)))) {
                var g = e.getValue();
                if (!mine.contains(g.path("id").asText()) && anchorAlive(g)) list.add(g);
            }
            var target = file(node);
            var tmp = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(tmp, Wire.JSON.writeValueAsString(out));
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return OptionalLong.of(st.epoch);
        } catch (IOException | RuntimeException e) {
            System.err.println("[node] could not share this node's leases: " + e.getMessage());
            return OptionalLong.empty();
        }
    }

    /** A grant of this home that covers this call now. */
    static Optional<JsonNode> covering(Vault vault, PeerIdentity peer, List<ProcessTree.RawLink> chain, VerbClass tier) {
        for (var e : live(vault)) {
            var g = e.getValue();
            if (VerbClass.valueOf(g.path("tier").asText("READ")).ordinal() < tier.ordinal()) continue;
            var client = g.path("client");
            if (!client.isNull() && !client.asText().equalsIgnoreCase(peer.imagePath())) continue;
            var pid = g.path("anchorPid").asLong();
            var start = g.path("anchorStart").asText();
            if (chain.stream().anyMatch(l -> l.pid() == pid && l.startInstant().map(s -> s.toString().equals(start)).orElse(false)))
                return Optional.of(g);
        }
        return Optional.empty();
    }

    /** Every grant of this home that still counts, each with the node that wrote it. */
    static List<Map.Entry<String, JsonNode>> live(Vault vault) {
        if (vault == null) return List.of();
        var key = key(vault);
        // no valid state (deleted, corrupted, an older copy put back): no shared lease counts
        return SharedLeaseState.read(key).map(st -> current(key, st, files())).orElse(List.of());
    }

    /** No approval of a tier lasts longer than its ceiling (CfuRules.longest; audit H1): an entry that ends later was not
     *  sealed by a node following the rules (a key read out of a process could seal ten years), and counts for nothing.
     *  A minute of slack for clocks. */
    static boolean withinCap(JsonNode g, Instant now) {
        var ends = Instant.parse(g.path("expiresAt").asText());
        var longest = Duration.ofMinutes(CfuRules.longest(VerbClass.valueOf(g.path("tier").asText("FULL"))) + 1);
        return now.isBefore(ends) && !ends.isAfter(now.plus(longest));
    }

    /** Sealed with this vault's key, of the current epoch, not withdrawn, not over, and no longer than any approval may be. */
    static List<Map.Entry<String, JsonNode>> current(byte[] key, SharedLeaseState st, List<Path> files) {
        var now = Instant.now();
        var out = new ArrayList<Map.Entry<String, JsonNode>>();
        for (var f : files) {
            var name = f.getFileName().toString();
            var node = name.substring(PREFIX.length(), name.length() - SUFFIX.length());
            try {
                for (var g : Wire.JSON.readTree(Files.readString(f)).path("grants"))
                    if (g instanceof ObjectNode o && sealed(key, node, o) && o.path("epoch").asLong(-1) == st.epoch
                            && !st.revoked.contains(o.path("id").asText()) && withinCap(o, now))
                        out.add(Map.entry(node, o));
            } catch (IOException | RuntimeException ignored) {
                // missing, half written, or not ours: nothing in it counts
            }
        }
        return out;
    }

    static List<Path> files() {
        try (var files = Files.list(Home.subdir("run"))) {
            return files.filter(f -> f.getFileName().toString().startsWith(PREFIX) && f.getFileName().toString().endsWith(SUFFIX)).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    static boolean anchorAlive(JsonNode g) {
        return ProcessHandle.of(g.path("anchorPid").asLong()).filter(ProcessHandle::isAlive).flatMap(h -> h.info().startInstant())
                .map(s -> s.toString().equals(g.path("anchorStart").asText())).orElse(false);
    }

    static void revoke(Vault vault, String id) {
        if (vault != null) SharedLeaseState.revoke(key(vault), id);
    }

    /** Ends every lease given so far anywhere in this home. */
    static void clearAll(Vault vault) {
        if (vault != null) SharedLeaseState.clear(key(vault));
        for (var f : files()) {
            try {
                Files.deleteIfExists(f);
            } catch (IOException ignored) {
            }
        }
    }

    /** Empty when there is no valid state: then nothing shared counts. */
    static OptionalLong epoch(Vault vault) {
        return vault == null ? OptionalLong.empty() : SharedLeaseState.read(key(vault)).map(st -> OptionalLong.of(st.epoch)).orElse(OptionalLong.empty());
    }

    static Set<String> revoked(Vault vault) {
        return vault == null ? Set.of() : SharedLeaseState.read(key(vault)).<Set<String>>map(st -> st.revoked).orElse(Set.of());
    }

    static byte[] key(Vault vault) {
        var k = vault.handoverKey();
        try {
            var d = MessageDigest.getInstance("SHA-256");
            d.update("cfucli shared leases 1\0".getBytes(StandardCharsets.UTF_8));
            return d.digest(k);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            Arrays.fill(k, (byte) 0);
        }
    }

    /** Everything an entry says is sealed, the display fields {@code anchor} and {@code detail} too (audit I3), so
     *  what {@code cfucli leases} shows cannot be edited by a program that lacks the vault key. */
    static String entryText(String node, JsonNode g) {
        return legacyEntryText(node, g) + "\n" + g.path("anchor").asText() + "\n" + g.path("detail").asText();
    }

    /** How entries were sealed before the display fields were: still accepted, so approvals given before an update
     *  survive it; every entry a node writes now is sealed with {@link #entryText}. */
    static String legacyEntryText(String node, JsonNode g) {
        return String.join("\n", node, g.path("id").asText(), g.path("epoch").asText(), g.path("tier").asText(),
                g.path("client").isNull() ? "*" : g.path("client").asText(), g.path("anchorPid").asText(), g.path("anchorStart").asText(),
                g.path("expiresAt").asText());
    }

    static boolean sealed(byte[] key, String node, JsonNode g) {
        var have = g.path("mac").asText("").getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(mac(key, entryText(node, g)).getBytes(StandardCharsets.US_ASCII), have)
                || MessageDigest.isEqual(mac(key, legacyEntryText(node, g)).getBytes(StandardCharsets.US_ASCII), have);
    }

    static String mac(byte[] key, String text) {
        try {
            var m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(m.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private SharedLeases() {}
}
