package android.widget;
public class Spinner extends AbsSpinner {
    public Spinner(android.content.Context c) { super(c); }
    @Override public String words() { return adapter == null || adapter.getCount() == 0 ? "" : "▾ " + adapter.getItem(position); }
}
