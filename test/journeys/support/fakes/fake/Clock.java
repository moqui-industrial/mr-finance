package fake;

import java.time.*;

/**
 * The phone's calendar clock in a journey. The released classes read it in place of the system clock: the runner
 * rewrites their calls of System.currentTimeMillis and of the java.time now() methods to these methods (Clocked.java).
 * It starts at the system property journey.now (epoch milliseconds; Journey sets a fixed date for each step) and moves
 * only with the device clock (Device.advance). A new app process goes on from the time the last one reached.
 */
public final class Clock {
    private static long base = Long.parseLong(System.getProperty("journey.now"));
    private static final long start = Device.START;
    public static final ZoneId zone = ZoneId.systemDefault();

    public static long currentTimeMillis() { return base + (Device.now.clock - start); }
    public static java.time.Clock clock() { return java.time.Clock.fixed(Instant.ofEpochMilli(currentTimeMillis()), zone); }
    public static Instant instant() { return Instant.ofEpochMilli(currentTimeMillis()); }
    public static LocalDate localDate() { return LocalDate.now(clock()); }
    public static LocalDateTime localDateTime() { return LocalDateTime.now(clock()); }
    public static ZonedDateTime zonedDateTime() { return ZonedDateTime.now(clock()); }
    public static YearMonth yearMonth() { return YearMonth.now(clock()); }
    /** Sets the phone's date and time before the app starts, such as a month end: "2028-01-31T12:00". */
    public static void set(String localDateTime) {
        long at = LocalDateTime.parse(localDateTime).atZone(zone).toInstant().toEpochMilli();
        System.setProperty("journey.now", Long.toString(at));
        base = at - (Device.now.clock - start);
    }
    static void moved() { System.setProperty("journey.now", Long.toString(base + (Device.now.clock - start))); }
}
