package android.view;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;

public class ViewGroup extends View implements ViewParent {
    public static class LayoutParams {
        public static final int MATCH_PARENT = -1, WRAP_CONTENT = -2;
        public int width, height;
        public LayoutParams(int w, int h) { width = w; height = h; }
    }
    public static class MarginLayoutParams extends LayoutParams {
        public int leftMargin, topMargin, rightMargin, bottomMargin, marginEnd;
        public MarginLayoutParams(int w, int h) { super(w, h); }
        public void setMarginEnd(int m) { marginEnd = m; }
        public int getMarginEnd() { return marginEnd; }
    }
    final List<View> children = new ArrayList<>();
    public ViewGroup(Context c) { super(c); }
    public void addView(View v) {
        if (v.parent != null) throw new IllegalStateException("The specified child already has a parent.");
        v.parent = this;
        children.add(v);
    }
    public void addView(View v, LayoutParams p) { v.params = p; addView(v); }
    public void addView(View v, int w, int h) { v.params = new LayoutParams(w, h); addView(v); }
    public void removeAllViews() { for (View v : children) v.parent = null; children.clear(); }
    public void removeView(View v) { if (children.remove(v)) v.parent = null; }
    public int getChildCount() { return children.size(); }
    public View getChildAt(int i) { return children.get(i); }
    public List<View> children() { return children; }
    @Override public String words() {
        StringBuilder b = new StringBuilder(super.words());
        for (View v : children) if (v.getVisibility() == VISIBLE) { String w = v.words(); if (!w.isEmpty()) b.append(b.length() == 0 ? "" : " | ").append(w); }
        return b.toString();
    }
}
