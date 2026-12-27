package android.content.res;
import android.util.DisplayMetrics;
public class Resources {
    public static final Resources INSTANCE = new Resources();
    final DisplayMetrics metrics = new DisplayMetrics();
    public DisplayMetrics getDisplayMetrics() { return metrics; }
}
