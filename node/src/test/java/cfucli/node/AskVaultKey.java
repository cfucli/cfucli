package cfucli.node;

import module java.base;

/** A child JVM of the test asking for the vault as a window does: only the node its command line names
 *  (DelegatedUnlock.ARG). Prints "handed" or "refused". */
public final class AskVaultKey {

    public static void main(String[] args) {
        var from = DelegatedUnlock.named(List.of(args)).orElse(null);
        System.out.println(DelegatedUnlock.ask("child", from, w -> {}).isPresent() ? "handed" : "refused");
        System.exit(0);
    }

    private AskVaultKey() {}
}
