package android.widget;
public class ProgressBar extends android.view.View {
    int max = 100, progress; android.content.res.ColorStateList tint;
    public ProgressBar(android.content.Context c) { super(c); }
    public ProgressBar(android.content.Context c, android.util.AttributeSet a, int style) { super(c); }
    public int getMax() { return max; }
    public void setMax(int m) { max = m; }
    public int getProgress() { return progress; }
    public void setProgress(int p) { progress = p; }
    public android.content.res.ColorStateList getProgressTintList() { return tint; }
    public void setProgressTintList(android.content.res.ColorStateList t) { tint = t; }
}
