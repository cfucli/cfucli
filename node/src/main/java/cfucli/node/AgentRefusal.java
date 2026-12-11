package cfucli.node;

import cfucli.relay.Vault;

/** Why this JVM will not open the vault, or null: a java agent is present and the vault file's header does not carry the
 *  test mark. Read without a passphrase or a key, so the cli and the window can say it BEFORE asking for one. */
public final class AgentRefusal {

    public static String reason() {
        // a vault that does not exist is refused too (the create dialog would take a new passphrase), unless it is a test vault
        // being made, which only the cli's --test-vault does, and not through a prompt in this JVM
        try {
            JvmAgents.refuse(Vault.exists() && Vault.headerTest());
            return null;
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
    }

    /** One line for a person about to type a passphrase, or null: an agent is present (the vault may still be allowed). */
    public static String warning() {
        var s = JvmAgents.source.get();
        return s == JvmAgents.Source.NONE ? null : "a java agent runs in this cfucli (" + (s == JvmAgents.Source.ENV ? "from the environment" : "on its command line")
                + "): it can read what is typed. Type a real passphrase only if you started it that way yourself.";
    }

    /** N6: why THIS JVM (the cli's own) must not be typed into, or null: its options come from the environment. */
    public static String ownEnvRefusal() {
        if (JvmAgents.source.get() != JvmAgents.Source.ENV) return null;
        try {
            JvmAgents.refuse(false);
            return null;
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
    }

    /** Whether THIS JVM has an agent on its own command line and nowhere else (the cli of a test harness). */
    public static boolean commandLineAgentHere() {
        return JvmAgents.source.get() == JvmAgents.Source.COMMAND_LINE;
    }

    private AgentRefusal() {}
}
