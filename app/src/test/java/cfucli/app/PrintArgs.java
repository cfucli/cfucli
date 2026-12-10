package cfucli.app;

/** A child process for SpawnArgsTest: prints each argument it got on a line of its own. */
public final class PrintArgs {

    public static void main(String[] args) {
        for (var a : args) System.out.println("[" + a + "]");
    }

    private PrintArgs() {}
}
