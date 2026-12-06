package cfucli.relay;

import module java.base;

/** A second cfucli process holding the vault, for {@link VaultTwoHoldersTest}: opens it with the
 *  handed-over key read from stdin, then adds {@code count} credentials named {@code prefix-i}. */
public final class VaultWriterProbe {

    public static void main(String[] args) throws IOException {
        System.setProperty("user.home", args[0]);
        var key = Base64.getDecoder().decode(new BufferedReader(new InputStreamReader(System.in)).readLine().strip());
        var v = Vault.openWithKey(key);
        for (var i = 0; i < Integer.parseInt(args[2]); i++) {
            var name = args[1] + "-" + i;
            v.change(d -> d.withSecret(name, Map.of("by", args[1])));
        }
        System.out.println("done");
    }

    private VaultWriterProbe() {}
}
