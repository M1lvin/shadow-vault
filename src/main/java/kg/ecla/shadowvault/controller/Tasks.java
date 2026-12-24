package kg.ecla.shadowvault.controller;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javafx.application.Platform;
import kg.ecla.shadowvault.AppContext;

// One scope per screen. All mutable task bookkeeping belongs to the FX thread.
final class Tasks implements AutoCloseable {
    private final AppContext context;
    private final BooleanSupplier current;
    private final Set<Job<?>> jobs = new HashSet<>();
    private boolean closed;

    Tasks(AppContext context, BooleanSupplier current) {
        this.context = context;
        this.current = current;
    }

    <T> Runnable run(Callable<T> work, Consumer<T> success, Consumer<Exception> failure) {
        return run(work, success, failure, false);
    }

    <T> Runnable run(Callable<T> work, Consumer<T> success, Consumer<Exception> failure, boolean interruptible) {
        if (closed) throw new IllegalStateException("Screen is closed.");
        Job<T> job = new Job<>(interruptible);
        jobs.add(job);
        job.future = context.submit(() -> {
            try {
                T result = work.call();
                Platform.runLater(() -> job.publish(() -> success.accept(result)));
            } catch (Exception e) {
                Platform.runLater(() -> job.publish(() -> failure.accept(e)));
            }
        });
        return job::cancel;
    }

    // If a queued login is cancelled before it starts, the service cannot wipe its inputs.
    <T> Runnable sensitive(Callable<T> work, Consumer<T> success, Consumer<Exception> failure, char[]... inputs) {
        var claimed = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable cancel = run(() -> {
            if (!claimed.compareAndSet(false, true)) throw new java.util.concurrent.CancellationException();
            try { return work.call(); }
            finally { for (var input : inputs) java.util.Arrays.fill(input, '\0'); }
        }, success, failure, true);
        return () -> {
            cancel.run();
            if (claimed.compareAndSet(false, true))
                for (var input : inputs) java.util.Arrays.fill(input, '\0');
        };
    }

    @Override
    public void close() {
        closed = true;
        for (Job<?> job : Set.copyOf(jobs)) job.cancel();
    }

    // Authentication owns password arrays and must run its finally blocks.
    void detachAuthentication() {
        closed = true;
        jobs.clear();
    }

    private final class Job<T> {
        private final boolean interruptible;
        private Future<?> future;

        Job(boolean interruptible) { this.interruptible = interruptible; }

        void cancel() {
            if (jobs.remove(this)) future.cancel(interruptible);
        }

        void publish(Runnable callback) {
            if (jobs.remove(this) && !closed && current.getAsBoolean()) callback.run();
        }
    }
}
