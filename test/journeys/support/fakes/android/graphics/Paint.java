package android.graphics;
public class Paint {
    public enum Style { FILL, STROKE }
    public enum Join { MITER, ROUND }
    int color; float stroke; Style style; Join join;
    Shader shader;
    public Paint(int flags) {}
    public Shader getShader() { return shader; }
    public Shader setShader(Shader s) { shader = s; return s; }
    public int getColor() { return color; }
    public void setColor(int c) { color = c; }
    public float getStrokeWidth() { return stroke; }
    public void setStrokeWidth(float w) { stroke = w; }
    public Style getStyle() { return style; }
    public void setStyle(Style s) { style = s; }
    public Join getStrokeJoin() { return join; }
    public void setStrokeJoin(Join j) { join = j; }
}
