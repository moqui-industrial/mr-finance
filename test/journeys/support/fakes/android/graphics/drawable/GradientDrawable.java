package android.graphics.drawable;
public class GradientDrawable extends Drawable {
    public static final int RECTANGLE = 0, OVAL = 1;
    public float radius; public int color, shape;
    public GradientDrawable() {}
    public float getCornerRadius() { return radius; }
    public void setCornerRadius(float r) { radius = r; }
    public void setColor(int c) { color = c; }
    public int getShape() { return shape; }
    public void setShape(int s) { shape = s; }
}
