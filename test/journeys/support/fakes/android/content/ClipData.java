package android.content;
public class ClipData {
    public static class Item { final CharSequence text; Item(CharSequence t) { text = t; } public CharSequence getText() { return text; } }
    final Item item;
    ClipData(CharSequence t) { item = new Item(t); }
    public static ClipData newPlainText(CharSequence label, CharSequence text) { return new ClipData(text); }
    public int getItemCount() { return 1; }
    public Item getItemAt(int i) { return item; }
}
