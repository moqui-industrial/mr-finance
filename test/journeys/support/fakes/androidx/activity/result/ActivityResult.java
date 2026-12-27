package androidx.activity.result;
public final class ActivityResult {
    final int code;
    public ActivityResult(int code, android.content.Intent data) { this.code = code; }
    public int getResultCode() { return code; }
}
