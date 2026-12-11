package cfucli.node;

/** A JVM that restricts its own process DACL (ProcessDacl.apply), says so, and waits, for ProcessDaclTest to open from outside. */
public final class HardenedIdleJvm {

    public static void main(String[] args) throws InterruptedException {
        ProcessDacl.apply();
        System.out.println("hardened");
        System.out.flush();
        Thread.sleep(120_000);
    }

    private HardenedIdleJvm() {}
}
