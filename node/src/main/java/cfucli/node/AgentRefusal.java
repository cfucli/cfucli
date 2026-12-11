package cfucli.node;

import cfucli.relay.Vault;

/** Why this JVM will not open the vault, or null: a java agent is present and the vault file's header does not carry the
 *  test mark. Read without a passphrase or a key, so the cli and the window can say it BEFORE asking for one. */
public final class AgentRefusal {

    public static String reason() {
        if (!Vault.exists() || Vault.headerTest() || !JvmAgents.detect.getAsBoolean()) return null;
        try {
            JvmAgents.refuse(false);
            return null;
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
    }

    private AgentRefusal() {}
}
