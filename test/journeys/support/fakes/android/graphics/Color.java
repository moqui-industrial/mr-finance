package android.graphics;
public class Color {
    public static final int WHITE = -1, LTGRAY = -3355444, TRANSPARENT = 0, BLACK = -16777216;
    public static int rgb(int r, int g, int b) { return 0xff000000 | (r << 16) | (g << 8) | b; }
}
