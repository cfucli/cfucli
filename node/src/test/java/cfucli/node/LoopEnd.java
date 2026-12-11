package cfucli.node;

import module java.base;
import cfucli.record.Recorder;
import cfucli.relay.*;

/** One end of an in-process session for the route probes: frames go to the other end's mover, in
 *  order, on that end's own dispatch thread, as the relay would deliver them. */
final class LoopEnd implements FileEnd {

    final String name;
    final Settings settings;
    final FileMover mover = new FileMover(this);
    final ExecutorService inbox = Executors.newSingleThreadExecutor();
    LoopEnd peer;
    boolean mayRun = true;
    java.util.function.Predicate<String> programAnswer = n -> true;

    LoopEnd(String name, Settings settings) {
        this.name = name;
        this.settings = settings;
    }

    static LoopEnd[] pair(Settings a, Settings b) {
        var x = new LoopEnd("A", a);
        var y = new LoopEnd("B", b);
        x.peer = y;
        y.peer = x;
        return new LoopEnd[]{x, y};
    }

    @Override public void send(FrameType type, byte[] payload) {
        peer.inbox.submit(() -> peer.mover.onFrame(Frame.of(type, 0, payload, Direction.HOST_TO_VIEWER)));
    }

    @Override public void note(String text) { System.out.println("  [" + name + "] " + text); }
    @Override public Recorder recorder() { return null; }
    @Override public Settings settings() { return settings; }
    @Override public boolean sameMachine() { return false; }
    @Override public boolean refuse(String what) { return false; }
    @Override public boolean allowProgram(String xferId, String name, String target, long size) { return ProgramAsk.decide(mayRun, () -> programAnswer.test(name)); }
    @Override public boolean peerShared() { return false; }
    @Override public boolean attached() { return true; }

    void close() {
        mover.close();
        inbox.shutdownNow();
    }
}
