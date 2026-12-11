package cfucli.node;

/** The gate's answer for one call. A refusal's code tells the client what it can do next:
 *  {@code passphrase} - ask the passphrase in the terminal and call again with it. */
public sealed interface Verdict {

    String PASSPHRASE = "passphrase", WRONG = "wrong-passphrase", NOT_APPROVED = "not-approved", NO_VAULT = "no-vault", AGENT = "agent-refused";

    Verdict ALLOW = new Allow();

    record Allow() implements Verdict {}

    record Refuse(String code, String message) implements Verdict {}
}
