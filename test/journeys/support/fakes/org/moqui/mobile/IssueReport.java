package org.moqui.mobile;
/** The report menu button and the action trace, without the report editor (tests/report covers the packet). */
public final class IssueReport {
    public static void initialize(android.content.Context c) {}
    public static void stopSharing() { synchronized (fake.Device.now.traces) { fake.Device.now.traces.add("stop"); } }
    public static void trace(String code) { synchronized (fake.Device.now.traces) { fake.Device.now.traces.add(code); } }
    public static android.widget.Button menu(android.app.Activity host) {
        android.widget.Button b = new android.widget.Button(host);
        b.setText("⋮");
        b.setContentDescription("More options");
        return b;
    }
}
