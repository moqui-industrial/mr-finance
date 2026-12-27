package androidx.activity;
public abstract class OnBackPressedCallback {
    boolean enabled;
    public OnBackPressedCallback(boolean enabled) { this.enabled = enabled; }
    public final boolean isEnabled() { return enabled; }
    public final void setEnabled(boolean e) { enabled = e; }
    public abstract void handleOnBackPressed();
}
