package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;

/** The node's hold on the vault: opened once with the passphrase, kept in memory until the node
 *  stops. Nothing here returns the private key or the passphrase. Every change asks the passphrase
 *  again ({@link #changing}), because a shell running as this user can reach the node too. */
final class NodeVault {

    static final String GONE = "There is no vault any more: it was reset. Choose a new passphrase.";

    volatile Vault open;
    /** Whether a vault existed in this home: decided once when the node starts (re-audit 1, C1), and set for good when
     *  this node opens or makes one. Never cleared, so moving the vault and its traces out of the home later never reads
     *  as "none yet": only a node started in a home where none was ever made lets everyone in. */
    volatile boolean held = Vault.everMade();

    /** Every way in ends here, with the vault read but not yet held: in a JVM that runs an agent only a vault whose
     *  authenticated header mark opened (the callers refuse on the header first, before any key is derived). */
    void opened(Vault v) {
        JvmAgents.refuse(v.isTest());
        open = v;
        held = true;
        Secrets.attach(v);
    }

    /** For the gate (audit C1): decided from what this node holds, never from the file alone. */
    VaultState state() {
        if (open != null || Vault.exists()) {
            held = true;
            return VaultState.PRESENT;
        }
        if (held || Vault.everMade()) {
            held = true;
            return VaultState.GONE;
        }
        return VaultState.NONE_YET;
    }

    /** {@code create}: no vault exists yet and the cli asked the passphrase twice. */
    JsonNode unlock(JsonNode a) {
        var pass = pass(a, "passphrase");
        try {
            if (open == null) {
                var create = Wire.bool(a, "create", false);
                var test = create && Wire.bool(a, "test", false);
                // before any key is derived: a real vault is refused in an agent JVM without the passphrase being used
                JvmAgents.refuse(create ? test : Vault.headerTest());
                if (!create && !Vault.exists()) throw new IllegalStateException(GONE);
                opened(create ? Vault.create(pass, test) : guarded(() -> Vault.open(pass)));
            } else if (pass.length > 0) {
                // Already open: a passphrase sent anyway is still checked, because proving it earns
                // the caller a lease (NodeGate.unlockedBy).
                var v = open;
                guarded(() -> {
                    v.require(pass);
                    return v;
                });
            }
            return status();
        } finally {
            Arrays.fill(pass, '\0');
        }
    }

    /** Proves the passphrase for a lease. A closed vault is opened by it (true), so the first call
     *  that asks the passphrase also unlocks the node: the passphrase is typed once, not twice. */
    boolean prove(char[] pass) {
        if (open == null) {
            if (!Vault.exists()) throw new IllegalStateException(GONE);
            JvmAgents.refuse(Vault.headerTest());
            opened(guarded(() -> Vault.open(pass)));
            return true;
        }
        var v = open;
        guarded(() -> {
            v.require(pass);
            return v;
        });
        return false;
    }

    /** Opened with the key another cfucli process handed over (VaultHandover); no passphrase. */
    synchronized void openWith(byte[] key) {
        try {
            if (open == null) {
                JvmAgents.refuse(Vault.headerTest());
                opened(Vault.openWithKey(key));
            }
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    com.fasterxml.jackson.databind.node.ObjectNode status() {
        var n = Wire.obj().put("exists", Vault.exists()).put("unlocked", open != null);
        if (open == null && AgentRefusal.reason() != null) n.put("refused", AgentRefusal.reason());
        if (AgentRefusal.warning() != null) n.put("agent", AgentRefusal.warning());
        if (open != null) {
            if (open.isTest()) n.put("testVault", true);
            var k = open.machineKey();
            n.put("publicKey", k.publicKeyText()).put("fingerprint", k.fingerprint());
        }
        return n;
    }

    JsonNode passphrase(JsonNode a) {
        var old = pass(a, "passphrase");
        var fresh = pass(a, "newPassphrase");
        try {
            var v = require();
            opened(guarded(() -> v.changePassphrase(old, fresh)));
            return status();
        } finally {
            Arrays.fill(old, '\0');
            Arrays.fill(fresh, '\0');
        }
    }

    /** Needs the current passphrase. Forgotten: VaultForget. */
    JsonNode reset(JsonNode a) {
        changing(a);
        drop();
        return Wire.obj().put("movedTo", Vault.reset().toString());
    }

    /** Lets go of the vault this node holds open, if any: it was reset. */
    void drop() {
        if (open == null) return;
        open = null;
        Secrets.detach();
    }

    /** The open vault, after checking the passphrase that came with this change. */
    Vault changing(JsonNode a) {
        var v = require();
        var pass = pass(a, "passphrase");
        try {
            guarded(() -> {
                v.require(pass);
                return v;
            });
            return v;
        } finally {
            Arrays.fill(pass, '\0');
        }
    }

    /** A passphrase check, under the growing wait that follows wrong ones (UnlockBackoff). */
    static <T> T guarded(java.util.function.Supplier<T> check) {
        UnlockBackoff.check();
        try {
            var r = check.get();
            UnlockBackoff.succeeded();
            return r;
        } catch (SecurityException e) {
            UnlockBackoff.failed();
            throw new SecurityException("That passphrase is not right.", e);
        }
    }

    Vault require() {
        var v = open;
        if (v == null) throw new IllegalStateException("cfucli is locked: run cfucli unlock");
        return v;
    }

    JsonNode op(JsonNode a) {
        return switch (Wire.str(a, "do", "status")) {
            case "reset" -> reset(a);
            case "passphrase" -> passphrase(a);
            case "mark-test" -> {
                changing(a).markTest();
                yield status();
            }
            case "verify" -> {
                // what an approval window asks; on a locked vault it opens it, or a right passphrase would read as wrong (001J)
                var pass = pass(a, "passphrase");
                try {
                    prove(pass);
                } finally {
                    Arrays.fill(pass, '\0');
                }
                yield status();
            }
            default -> status();
        };
    }

    static char[] pass(JsonNode a, String key) {
        return Wire.str(a, key, "").toCharArray();
    }
}
