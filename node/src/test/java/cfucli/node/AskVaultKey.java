package cfucli.node;

import module java.base;

/** A child JVM of the test asking a node for the vault key, as a forged "window started by a trusted window" would
 *  (audit M1): same program as its parent, which the node trusts. Prints "handed" or the refusal's code. */
public final class AskVaultKey {

    public static void main(String[] args) {
        var res = NodeCall.exchange(NodeInfo.read(args[0]).orElseThrow(), Wire.request("vaultKey", Map.of("node", "forged")),
                Duration.ofSeconds(20), w -> {});
        System.out.println(res.path("ok").asBoolean(false) ? "handed" : res.path("code").asText("refused"));
    }

    private AskVaultKey() {}
}
