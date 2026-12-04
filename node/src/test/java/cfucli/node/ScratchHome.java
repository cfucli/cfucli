package cfucli.node;

import module java.base;

/** Probes start sessions and write databases under user.home, so they must never run on the real
 *  one: a -Duser.home given to mvn does not always reach the JVM that runs the probe. */
final class ScratchHome {

    static void require() {
        var home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        var real = Path.of(Objects.requireNonNullElse(System.getenv("USERPROFILE"), System.getenv("HOME"))).toAbsolutePath().normalize();
        if (home.equals(real)) {
            System.err.println("refusing to run: user.home is the real home " + home + " - pass -Duser.home=<scratch dir> to the java that runs this");
            System.exit(2);
        }
    }

    private ScratchHome() {}
}
