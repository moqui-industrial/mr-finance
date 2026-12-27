package fake;

import java.io.File;
import java.util.*;

/**
 * The fake phone of one app process: its main thread queue, its clock, its toasts, the started activities, the screen
 * lock prompt and the Plaid Link launches. The phone storage (files, keys) is a folder that outlives the process.
 * No sleeps, no timed waits: a step drains the queue, and the clock moves only when a step moves it.
 */
public final class Device {
    public static final Device now = new Device();
    public final Thread main = Thread.currentThread();
    public final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    public static final class Timer { public final Runnable run; public final long at; Timer(Runnable r, long a) { run = r; at = a; } }
    public final List<Timer> timers = new ArrayList<>();
    public static final long START = 1_000_000L;
    public long clock = START;
    public final List<String> toasts = new ArrayList<>();
    public final List<android.content.Intent> started = new ArrayList<>();
    public final List<String> traces = new ArrayList<>();
    public final Map<String, Map<String, Object>> prefs = new HashMap<>();
    /** The open screen lock prompt, if any. */
    public android.hardware.biometrics.BiometricPrompt prompt;
    public android.app.KeyguardManager.Confirm confirm;
    /** The Plaid Link and other activity-for-result launches, in order. */
    public final List<Object[]> launches = new ArrayList<>();
    public boolean secure = true, browsers = true, failWrites = false;
    public int sdk = 35;
    public CharSequence clipboard;

    public File storage() {
        File dir = new File(System.getProperty("journey.device"));
        dir.mkdirs();
        return dir;
    }

    public void post(Runnable r) { synchronized (queue) { queue.add(r); queue.notifyAll(); } }
    public void postDelayed(Runnable r, long ms) { synchronized (queue) { timers.add(new Timer(r, clock + ms)); } }
    public void remove(Runnable r) {
        synchronized (queue) { timers.removeIf(t -> t.run == r); queue.removeIf(q -> q == r); }
    }
    /** Runs the queued main thread work. Returns whether anything ran. */
    public boolean drain() {
        boolean ran = false;
        while (true) {
            Runnable r;
            synchronized (queue) { r = queue.poll(); }
            if (r == null) return ran;
            ran = true;
            r.run();
        }
    }
    /** Runs only the first queued task. */
    public boolean runOne() {
        Runnable r;
        synchronized (queue) { r = queue.poll(); }
        if (r == null) return false;
        r.run();
        return true;
    }
    /** Blocks until some thread posts to the main queue: an event, not a timeout. */
    public void awaitPost() throws InterruptedException {
        synchronized (queue) { while (queue.isEmpty()) queue.wait(); }
    }
    /** Moves the clock and runs each timer that is due, in time order. */
    public void advance(long ms) {
        long end = clock + ms;
        while (true) {
            Timer next = null;
            synchronized (queue) {
                for (Timer t : timers) if (t.at <= end && (next == null || t.at < next.at)) next = t;
                if (next != null) timers.remove(next);
            }
            if (next == null) break;
            clock = Math.max(clock, next.at);
            next.run.run();
            drain();
        }
        clock = end;
        Clock.moved();
    }
}
