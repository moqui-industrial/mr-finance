package android.view;

import android.content.Context;
import android.graphics.drawable.Drawable;
import fake.Device;

/** A view a step can read and touch: its words, its state, its children (in ViewGroup) and its listeners. */
public class View {
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8, IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS = 8, IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS = 8;
    public interface OnClickListener { void onClick(View v); }
    protected final Context context;
    ViewGroup parent; int visibility = VISIBLE; boolean enabled = true, focusable, clickable, filterTouches, selected, saveEnabled = true;
    CharSequence description; Drawable background, foreground; OnClickListener click;
    ViewGroup.LayoutParams params; int minimumWidth, minimumHeight, contentCapture, autofill, paddingLeft, paddingTop;
    public View(Context c) { context = c; }
    public Context getContext() { return context; }
    public int getVisibility() { return visibility; }
    public void setVisibility(int v) { visibility = v; }
    /** Shown when it and each parent up to the window are visible. */
    public boolean isShown() { return visibility == VISIBLE && (parent == null || parent.isShown()); }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean e) { enabled = e; }
    public boolean isSelected() { return selected; }
    public void setSelected(boolean s) { selected = s; }
    public CharSequence getContentDescription() { return description; }
    public void setContentDescription(CharSequence d) { description = d; }
    public Drawable getBackground() { return background; }
    public void setBackground(Drawable d) { background = d; }
    public Drawable getForeground() { return foreground; }
    public void setForeground(Drawable d) { foreground = d; }
    public void setBackgroundColor(int c) {}
    public void setOnClickListener(OnClickListener l) { click = l; clickable = true; }
    public boolean performClick() { if (click == null || !enabled) return false; click.onClick(this); return true; }
    public boolean isClickable() { return clickable; }
    public void setClickable(boolean c) { clickable = c; }
    public boolean hasClick() { return click != null; }
    public void setPadding(int l, int t, int r, int b) { paddingLeft = l; paddingTop = t; }
    public boolean isFocusable() { return focusable; }
    public void setFocusable(boolean f) { focusable = f; }
    public boolean getFilterTouchesWhenObscured() { return filterTouches; }
    public void setFilterTouchesWhenObscured(boolean f) { filterTouches = f; }
    public ViewGroup.LayoutParams getLayoutParams() { return params; }
    public void setLayoutParams(ViewGroup.LayoutParams p) { params = p; }
    public int getMinimumWidth() { return minimumWidth; }
    public void setMinimumWidth(int w) { minimumWidth = w; }
    public int getMinimumHeight() { return minimumHeight; }
    public void setMinimumHeight(int h) { minimumHeight = h; }
    public boolean isSaveEnabled() { return saveEnabled; }
    public void setSaveEnabled(boolean s) { saveEnabled = s; }
    public int getImportantForContentCapture() { return contentCapture; }
    public void setImportantForContentCapture(int i) { contentCapture = i; }
    public int getImportantForAutofill() { return autofill; }
    public void setImportantForAutofill(int i) { autofill = i; }
    public boolean isAttachedToWindow() { return true; }
    public ViewParent getParent() { return parent; }
    public boolean post(Runnable r) { Device.now.post(r); return true; }
    public boolean postDelayed(Runnable r, long ms) { Device.now.postDelayed(r, ms); return true; }
    public boolean removeCallbacks(Runnable r) { Device.now.remove(r); return true; }
    public int getWidth() { return 0; }
    public int getHeight() { return 0; }
    public int getScrollY() { return 0; }
    public void scrollTo(int x, int y) {}
    protected void onDraw(android.graphics.Canvas c) {}
    /** The words of this view and its children, as a screen reader reads them. */
    public String words() { return description == null ? "" : description.toString(); }
}
