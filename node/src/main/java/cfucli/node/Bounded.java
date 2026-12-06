package cfucli.node;

import module java.base;

/** A call that may sit on a dead path, given a time to answer in. The work runs on its own virtual
 *  thread, so the caller never waits longer than {@code limit}; a late answer is dropped. */
final class Bounded {

    private Bounded() {
    }

    /** The answer, or empty when the call did not answer in time or threw. */
    static <T> Optional<T> call(Duration limit, Supplier<T> work) {
        var f = new CompletableFuture<T>();
        Thread.ofVirtual().name("bounded call").start(() -> {
            try {
                f.complete(work.get());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        try {
            return Optional.ofNullable(f.get(limit.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException | ExecutionException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
