package cfucli.node;

/** A JVM that says it is up and then waits, for JvmHardeningTest to point jcmd at. */
public final class IdleJvm {

    public static void main(String[] args) throws InterruptedException {
        System.out.println("ready");
        System.out.flush();
        Thread.sleep(120_000);
    }

    private IdleJvm() {}
}
