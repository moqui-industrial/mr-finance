package android.widget;
public abstract class AbsSpinner extends AdapterView<SpinnerAdapter> {
    SpinnerAdapter adapter;
    public AbsSpinner(android.content.Context c) { super(c); }
    public SpinnerAdapter getAdapter() { return adapter; }
    public void setAdapter(SpinnerAdapter a) { adapter = a; }
}
