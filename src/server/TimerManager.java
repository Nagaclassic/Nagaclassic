// Credits: NagasakiGG
package server;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * MoopleDEV TimerManager: one daemon thread for timed game events (buff expiry, delayed party buffs).
 * A task never runs under the lock of the code that scheduled it.
 */
public final class TimerManager {

    private static final Logger LOG = Logger.getLogger(TimerManager.class.getName());
    private static final TimerManager INSTANCE = new TimerManager();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "timer-manager");
        thread.setDaemon(true);
        return thread;
    });

    private TimerManager() {
    }

    public static TimerManager getInstance() {
        return INSTANCE;
    }

    /** Runs the task once after delay milliseconds; a failure is logged, not thrown. */
    public ScheduledFuture<?> schedule(Runnable task, long delay) {
        return executor.schedule(guarded(task), Math.max(0, delay), TimeUnit.MILLISECONDS);
    }

    /** Runs the task as soon as possible on the timer thread. */
    public void execute(Runnable task) {
        executor.execute(guarded(task));
    }

    private static Runnable guarded(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Timer task failed", failure);
            }
        };
    }
}
