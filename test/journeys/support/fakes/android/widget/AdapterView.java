package android.widget;
public abstract class AdapterView<T extends Adapter> extends android.view.ViewGroup {
    public interface OnItemSelectedListener {
        void onItemSelected(AdapterView<?> parent, android.view.View view, int position, long id);
        void onNothingSelected(AdapterView<?> parent);
    }
    OnItemSelectedListener selected; int position;
    public AdapterView(android.content.Context c) { super(c); }
    public abstract T getAdapter();
    public void setOnItemSelectedListener(OnItemSelectedListener l) { selected = l; }
    public OnItemSelectedListener getOnItemSelectedListener() { return selected; }
    public int getSelectedItemPosition() { return position; }
    public void setSelection(int p) { position = p; if (selected != null) selected.onItemSelected(this, null, p, p); }
}
