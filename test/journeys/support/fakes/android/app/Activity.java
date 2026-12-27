package android.app;

import android.content.ContextWrapper;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import fake.Device;

/** An activity on the fake phone: its window and content, and a touch that reaches the view under the finger. */
public class Activity extends ContextWrapper {
    public static final int RESULT_OK = -1, RESULT_CANCELED = 0;
    private final Window window = new Window();
    public View content; public boolean finished, destroyed;
    /** The view a step touches next; dispatchTouchEvent delivers the touch to it. */
    public View touched;
    public void onCreate(Bundle saved) {}
    public void onStart() {}
    public void onResume() {}
    public void onPause() {}
    public void onStop() {}
    public void onDestroy() { destroyed = true; }
    public void onUserInteraction() {}
    public boolean dispatchTouchEvent(MotionEvent event) {
        onUserInteraction();
        View v = touched;
        touched = null;
        if (v == null) return false;
        if (v.getFilterTouchesWhenObscured() && (event.getFlags() & MotionEvent.FLAG_WINDOW_IS_OBSCURED) != 0) return true;
        return v.performClick();
    }
    public Window getWindow() { return window; }
    public void setContentView(View v) { content = v; }
    public void finish() { finished = true; }
    public boolean isFinishing() { return finished; }
    public boolean isDestroyed() { return destroyed; }
    public void runOnUiThread(Runnable r) {
        if (Thread.currentThread() == Device.now.main) r.run(); else Device.now.post(r);
    }
}
