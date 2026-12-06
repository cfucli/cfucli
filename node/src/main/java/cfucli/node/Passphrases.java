package cfucli.node;

/** Asks the passphrase where the caller can: its terminal, or its own dialog. Null for none. */
@FunctionalInterface
public interface Passphrases {
    char[] ask(String why);
}
