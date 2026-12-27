package journeys;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.*;

/**
 * A small runner for the story journeys on the host JVM.
 * - Each step is a static method. Its title starts with the scenario step id.
 * - Each step runs in a fresh class loader and a fresh phone storage folder, so the app's static state starts empty,
 *   as after a force-stop, and no vault or key is left from another step.
 * - Each step runs on its own thread, the step's main thread, in its own thread group: the app's worker threads join it.
 * - No sleeps, timed waits, retries or wall clock. A wait ends on an event: a drained queue or a finished thread.
 * - Each step starts on the fixed date 2026-12-15 12:00 (fake.Clock, in the runner's time zone). The runner rewrites
 *   the released classes' clock reads to that clock (Clocked.java). A step may set another date before it starts the app.
 * - expectFailure(id, reason, body): a known bug in the release. It passes only while the bug is there.
 * - No network: every https request goes to the step's fake Plaid (fake.PlaidWire), or fails.
 *
 *   java -cp <classes> journeys.Journey <JourneyClass>... [--step <id>]...
 */
public final class Journey {
    public static final class Step {
        final String title, method;
        public Step(String title, String method) { this.title = title; this.method = method; }
        String id() { return title.split(" ", 2)[0]; }
    }

    public interface Body { void run() throws Exception; }

    /** A failed check: the only error that expectFailure accepts as the known bug. */
    public static final class Failed extends AssertionError {
        public Failed(String message) { super(message); }
    }

    public static void check(boolean ok, String what) { if (!ok) throw new Failed(what); }

    public static void same(Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) throw new Failed(what + ": expected <" + expected + "> but was <" + actual + ">");
    }

    public static void expectFailure(String id, String reason, Body body) throws Exception {
        try {
            body.run();
        } catch (Failed known) {
            System.out.println("    expected failure " + id + " (" + reason + "): " + known.getMessage());
            return;
        }
        throw new AssertionError(id + " now passes: the known bug is fixed. Remove expectFailure for this step. (" + reason + ")");
    }

    /**
     * Runs one static method of a journey in a new class loader: a new app process on the same phone storage, as after
     * a force-stop, a reboot or an app update. The fake Plaid of the caller stays: it is a server, not part of the app.
     */
    public static void inNewProcess(Class<?> journey, String method, String argument) throws Exception {
        try (URLClassLoader loader = new URLClassLoader(classPath(), ClassLoader.getPlatformClassLoader())) {
            Method m = loader.loadClass(journey.getName()).getDeclaredMethod(method, String.class);
            m.setAccessible(true);
            m.invoke(null, argument);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause != null && cause.getClass().getName().equals(Failed.class.getName())) throw new Failed(cause.getMessage());
            if (cause instanceof Exception) throw (Exception) cause;
            throw new AssertionError(cause);
        }
    }

    public static void main(String[] args) throws Exception {
        List<String> classes = new ArrayList<>(), only = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--step")) only.add(args[++i]);
            else classes.add(args[i]);
        }
        java.security.Security.insertProviderAt(new fake.AndroidKeyStore(), 1);
        URL.setURLStreamHandlerFactory(new fake.PlaidWire());
        URL[] path = classPath();
        int passed = 0, failed = 0;
        for (String name : classes) {
            Class<?> listing = Class.forName(name);
            Step[] steps = (Step[]) listing.getField("STEPS").get(null);
            for (Step step : steps) {
                if (!only.isEmpty() && !only.contains(step.id())) continue;
                File device = Files.createTempDirectory("journey-phone").toFile();
                System.setProperty("journey.device", device.getPath());
                System.getProperties().remove("journey.plaid");
                System.setProperty("journey.now", Long.toString(java.time.LocalDateTime.of(2026, 12, 15, 12, 0)
                    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()));
                Throwable[] error = new Throwable[1];
                try (URLClassLoader loader = new URLClassLoader(path, ClassLoader.getPlatformClassLoader())) {
                    ThreadGroup group = new ThreadGroup("app " + step.id());
                    Thread main = new Thread(group, () -> {
                        try {
                            Method m = loader.loadClass(name).getDeclaredMethod(step.method);
                            m.setAccessible(true);
                            m.invoke(null);
                        } catch (InvocationTargetException e) {
                            error[0] = e.getCause();
                        } catch (Throwable e) {
                            error[0] = e;
                        }
                    }, "main");
                    main.start();
                    main.join();
                }
                delete(device);
                if (error[0] == null) {
                    passed++;
                    System.out.println("ok " + simple(name) + " " + step.title);
                } else {
                    failed++;
                    System.out.println("not ok " + simple(name) + " " + step.title);
                    System.out.println("    " + error[0]);
                    for (StackTraceElement at : error[0].getStackTrace()) {
                        if (at.getClassName().startsWith("jdk.internal") || at.getClassName().startsWith("java.lang.reflect")) break;
                        System.out.println("      at " + at);
                    }
                }
            }
        }
        System.out.println("# journeys: " + passed + " passed, " + failed + " failed");
        // The app's check executors do not end by themselves: exit here.
        System.exit(failed > 0 || passed == 0 ? 1 : 0);
    }

    private static void delete(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File c : children) delete(c);
        f.delete();
    }

    private static String simple(String name) { return name.substring(name.lastIndexOf('.') + 1); }

    private static URL[] classPath() throws Exception {
        String[] parts = System.getProperty("java.class.path").split(File.pathSeparator);
        URL[] urls = new URL[parts.length];
        for (int i = 0; i < parts.length; i++) urls[i] = new File(parts[i]).toURI().toURL();
        return urls;
    }
}
