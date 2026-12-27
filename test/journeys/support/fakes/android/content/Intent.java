package android.content;
public class Intent {
    public static final String ACTION_VIEW = "android.intent.action.VIEW";
    public final String action; public final android.net.Uri data;
    public Intent(String action, android.net.Uri data) { this.action = action; this.data = data; }
    public android.net.Uri getData() { return data; }
    public String getAction() { return action; }
    @Override public String toString() { return action + " " + data; }
}
