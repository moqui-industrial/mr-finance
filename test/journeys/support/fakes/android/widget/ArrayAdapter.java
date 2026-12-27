package android.widget;
import java.util.List;
public class ArrayAdapter<T> implements SpinnerAdapter {
    final List<T> items;
    public ArrayAdapter(android.content.Context c, int layout, List<T> items) { this.items = items; }
    public int getCount() { return items.size(); }
    public T getItem(int i) { return items.get(i); }
}
