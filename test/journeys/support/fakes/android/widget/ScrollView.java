package android.widget;
public class ScrollView extends FrameLayout {
    boolean fill; int y;
    public ScrollView(android.content.Context c) { super(c); }
    public void setFillViewport(boolean f) { fill = f; }
    public boolean isFillViewport() { return fill; }
    @Override public int getScrollY() { return y; }
    @Override public void scrollTo(int x, int y) { this.y = y; }
}
