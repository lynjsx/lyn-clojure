package dev.lyn.clojure;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The time that a request may take: 60 seconds, or LYN_REQUEST_SECONDS (0: no limit). Java can't end a thread from
 * outside, so the compiler of .lynclj files writes tick() into each loop, and what waits (a sleep, a lock, a queue) is
 * interrupted. A loop inside a library notices neither.
 */
public final class Limit {
    /** An Error, so that (catch Exception e ...) inside the loop doesn't hold it up. */
    public static final class TooLong extends Error { TooLong(String m) { super(m); } }

    private static final int SECONDS = seconds(System.getenv("LYN_REQUEST_SECONDS"));
    private static final ThreadLocal<Watch> NOW = new ThreadLocal<>();

    private Limit() {}

    private static int seconds(String s) {
        try { return s == null || s.trim().isEmpty() ? 60 : Math.max(0, Integer.parseInt(s.trim())); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("LYN_REQUEST_SECONDS is a whole number of seconds, not " + s); }
    }

    private static final class Clock {
        static final ScheduledThreadPoolExecutor ALL = make();
        private static ScheduledThreadPoolExecutor make() {
            ScheduledThreadPoolExecutor c = new ScheduledThreadPoolExecutor(1, r -> { Thread t = new Thread(r, "lyn-request-time"); t.setDaemon(true); return t; });
            c.setRemoveOnCancelPolicy(true);
            return c;
        }
    }

    private static final class Watch implements Runnable {
        final Thread thread = Thread.currentThread();
        final Watch before = NOW.get();
        ScheduledFuture<?> alarm;
        boolean fired, done;

        public synchronized void run() { if (!done) { fired = true; thread.interrupt(); } }

        synchronized boolean over() { return fired; }

        void stop() {
            synchronized (this) { done = true; }
            alarm.cancel(false);
            NOW.set(before);
            if (fired) Thread.interrupted();
        }
    }

    /** Starts the clock for what this thread does now; the answer stops it. */
    public static Runnable watch() {
        if (SECONDS == 0) return () -> {};
        Watch w = new Watch();
        NOW.set(w);
        // again each second: something may have caught the first one
        w.alarm = Clock.ALL.scheduleAtFixedRate(w, SECONDS, 1, TimeUnit.SECONDS);
        return w::stop;
    }

    /** Stands in each loop of a .lynclj file. */
    public static void tick() {
        if (!Thread.currentThread().isInterrupted()) return;
        Watch w = NOW.get();
        if (w == null || !w.over()) return;
        Thread.interrupted();
        throw new TooLong("This request took longer than " + SECONDS + " seconds and was ended. Does a loop have an end? LYN_REQUEST_SECONDS sets the limit");
    }
}
