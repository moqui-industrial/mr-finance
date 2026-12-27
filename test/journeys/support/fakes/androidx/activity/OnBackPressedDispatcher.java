package androidx.activity;
import java.util.ArrayList;
import java.util.List;
public final class OnBackPressedDispatcher {
    final List<OnBackPressedCallback> callbacks = new ArrayList<>();
    public void addCallback(androidx.lifecycle.LifecycleOwner owner, OnBackPressedCallback c) { callbacks.add(c); }
    /** Returns whether a callback took the back press; otherwise the activity would finish. */
    public boolean onBackPressed() {
        for (int i = callbacks.size() - 1; i >= 0; i--) if (callbacks.get(i).isEnabled()) { callbacks.get(i).handleOnBackPressed(); return true; }
        return false;
    }
}
