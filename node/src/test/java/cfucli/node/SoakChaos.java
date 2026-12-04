package cfucli.node;

import module java.base;
import cfucli.relay.FaultProxy;

/** Random faults for the soak, every 30 to 120 seconds: a cut of the host's connection, the
 *  viewer's or both (a Wi-Fi change, a redeploy), or a silent stall of one or both for 5 to 40
 *  seconds (a sleeping laptop, a NAT that forgot the mapping), always ended with a cut as a real
 *  network change would. Each fault's end is handed to {@link SoakStats} to time the recovery. */
final class SoakChaos {

    static void run(FaultProxy viewer, int hostControl, SoakStats stats, Path log) {
        var rnd = new Random();
        try {
            while (true) {
                Thread.sleep(30_000 + rnd.nextInt(90_000));
                var who = switch (rnd.nextInt(3)) { case 0 -> "host"; case 1 -> "viewer"; default -> "both"; };
                var stall = rnd.nextInt(3) == 0;
                var ms = stall ? 5_000 + rnd.nextInt(35_000) : 0;
                SoakControl.append(log, Instant.now() + " fault " + (stall ? "stall " + ms + " ms " : "cut ") + who);
                if (stall) {
                    apply(who, viewer, hostControl, "stall");
                    Thread.sleep(ms);
                    apply(who, viewer, hostControl, "unstall");
                }
                apply(who, viewer, hostControl, "cut");
                stats.faultEnded(who + (stall ? " stall" : " cut"));
            }
        } catch (InterruptedException e) {
            viewer.stall(false);
        }
    }

    static void apply(String who, FaultProxy viewer, int hostControl, String command) {
        if (!"host".equals(who)) viewer.command(command);
        if (!"viewer".equals(who)) SoakControl.send(hostControl, command);
    }

    private SoakChaos() {}
}
