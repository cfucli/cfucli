package cfucli.relay;

import module java.base;

import static cfucli.relay.InOrder.*;

/** What a {@link RelayLink} does about a gap {@link InOrder} found: read the relay again, ask the
 *  sender for the missing seqs, or report them lost. And the sender's side: answer a RESEND with
 *  the frames from its {@link SentLog}, byte for byte, so the far end's seq check drops any it had. */
final class GapChase {

    static void tick(RelayLink link, Consumer<Frame> onFrame, Consumer<Throwable> onError) {
        switch (link.order.tick()) {
            case None n -> {}
            case Reread r -> {
                for (var rec : link.transport.read(link.inStream, r.fromId(), RelayLink.READ_BATCH, Duration.ZERO)) {
                    link.deliver(rec, onFrame, onError);
                }
            }
            case Ask a -> Thread.ofVirtual().start(() -> {
                try {
                    link.send(FrameType.RESEND, a.from() + " " + a.to());
                } catch (RuntimeException e) {
                    onError.accept(e);
                }
            });
            case GiveUp g -> {
                onError.accept(new IllegalStateException("frames " + g.from() + ".." + g.to() + " from the far end never arrived"
                        + " and could not be had again; carrying on without them"));
                for (var f : link.order.skipGap()) {
                    if (f.type() == FrameType.RESEND) resend(link, f);
                    else onFrame.accept(f);
                }
            }
        }
    }

    static void resend(RelayLink link, Frame ask) {
        var p = ask.asText().trim().split(" ");
        var from = Long.parseLong(p[0]);
        var to = Long.parseLong(p[1]);
        Thread.ofVirtual().start(() -> {
            synchronized (link) {
                for (var w : link.sent.range(from, to)) link.out.append(w);
            }
            link.resent.addAndGet(to - from + 1);
        });
    }

    private GapChase() {}
}
