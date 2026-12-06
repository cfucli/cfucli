package cfucli.relay;

import module java.base;

/** Named credentials (the sign-in, the Drive token) kept inside the vault, in the node's process
 *  only. Locked, there are none: a remote shell finds no token on disk, and the cli asks the node
 *  to do the work rather than to hand a token over. Files from before the vault ({@code
 *  account.json}, {@code drive.json}) are moved in on the first unlock and then deleted. */
public final class Secrets {

    public static final Map<String, String> LEGACY = Map.of("account", "account.json", "drive", "drive.json");

    static volatile Vault vault;
    static final AtomicLong STAMP = new AtomicLong(1);

    public static void attach(Vault v) {
        vault = v;
        LEGACY.forEach(Secrets::importLegacy);
        STAMP.incrementAndGet();
    }

    public static void detach() {
        vault = null;
        STAMP.incrementAndGet();
    }

    public static boolean unlocked() {
        return vault != null;
    }

    public static Optional<Map<String, String>> get(String name) {
        var v = vault;
        return v == null ? Optional.empty() : Optional.ofNullable(v.data().secrets().get(name));
    }

    public static void put(String name, Map<String, String> value) {
        var v = vault;
        if (v == null) throw new IllegalStateException("cfucli is locked: run cfucli unlock");
        v.change(d -> d.withSecret(name, value));
        STAMP.incrementAndGet();
    }

    public static void remove(String name) {
        var v = vault;
        if (v != null && v.data().secrets().containsKey(name)) v.change(d -> d.withSecret(name, null));
        STAMP.incrementAndGet();
    }

    /** Changes whenever a credential is stored, removed, or the vault opens or closes, here or in
     *  another cfucli process holding the same vault. */
    public static long stamp() {
        var v = vault;
        if (v != null) v.data();
        return STAMP.get();
    }

    static void changed() {
        STAMP.incrementAndGet();
    }

    static void importLegacy(String name, String file) {
        var p = Home.file(file);
        if (!Files.exists(p)) return;
        try {
            var n = LocalWire.parse(Files.readString(p, StandardCharsets.UTF_8));
            var m = new LinkedHashMap<String, String>();
            n.fields().forEachRemaining(e -> { if (e.getValue().isValueNode()) m.put(e.getKey(), e.getValue().asText()); });
            if (get(name).isEmpty()) put(name, m);
            Files.delete(p);
        } catch (IOException | RuntimeException e) {
            System.err.println("[vault] could not move " + p + " into the vault: " + e.getMessage());
        }
    }

    private Secrets() {}
}
