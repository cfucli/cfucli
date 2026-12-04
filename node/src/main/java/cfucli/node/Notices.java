package cfucli.node;

import module java.base;

/** warren reports from its connection threads and waits for the listener, so a listener that
 *  blocks (a recorder write, a stalled pipe) would hold up the connection itself. This hands each
 *  notice to a queue and lets one thread of its own pass them on; when the queue is full a notice
 *  is dropped, never the connection. */
final class Notices implements Consumer<String>, AutoCloseable {

    final BlockingQueue<String> queue = new LinkedBlockingQueue<>(500);
    final Thread drain;

    Notices(Consumer<String> sink) {
        drain = Thread.ofVirtual().name("warren notices").start(() -> {
            try {
                while (true) {
                    var n = queue.take();
                    try {
                        sink.accept(n);
                    } catch (RuntimeException ignored) {
                    }
                }
            } catch (InterruptedException ignored) {
            }
        });
    }

    @Override
    public void accept(String notice) {
        queue.offer(notice);
    }

    @Override
    public void close() {
        drain.interrupt();
    }
}
