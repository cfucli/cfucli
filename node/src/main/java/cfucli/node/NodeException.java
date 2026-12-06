package cfucli.node;

/** The node refused a request and said why. Carried separately so the cli can print the reason
 *  without a stack trace, which is what an agent reading stderr actually needs. {@code code} is the
 *  gate's refusal code when the gate refused ("passphrase", "wrong-passphrase", "not-approved"). */
public final class NodeException extends RuntimeException {

    public final String code;

    public NodeException(String message) {
        this(message, null);
    }

    public NodeException(String message, String code) {
        super(message);
        this.code = code;
    }
}
