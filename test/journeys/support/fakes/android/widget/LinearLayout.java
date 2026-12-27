package android.widget;
import android.content.Context;
import android.view.ViewGroup;
public class LinearLayout extends ViewGroup {
    public static final int HORIZONTAL = 0, VERTICAL = 1;
    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public float weight;
        public LayoutParams(int w, int h) { super(w, h); }
        public LayoutParams(int w, int h, float weight) { super(w, h); this.weight = weight; }
    }
    int orientation, gravity;
    public LinearLayout(Context c) { super(c); }
    public void setOrientation(int o) { orientation = o; }
    public int getOrientation() { return orientation; }
    public void setGravity(int g) { gravity = g; }
    public int getGravity() { return gravity; }
}
