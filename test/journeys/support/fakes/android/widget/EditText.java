package android.widget;

import android.content.Context;
import android.text.Editable;

/** A text field. Paste takes the clipboard text, as the context menu does. */
public class EditText extends TextView {
    final StringBuilder b = new StringBuilder();
    final Editable editable = new Editable() {
        public int length() { return b.length(); }
        public char charAt(int i) { return b.charAt(i); }
        public CharSequence subSequence(int s, int e) { return b.subSequence(s, e); }
        @Override public String toString() { return b.toString(); }
        public void clear() { b.setLength(0); }
        public Editable replace(int s, int e, CharSequence t) { b.replace(s, e, t.toString()); return this; }
    };
    public EditText(Context c) { super(c); }
    @Override public Editable getText() { return editable; }
    @Override public void setText(CharSequence t) { b.setLength(0); if (t != null) b.append(t); }
    @Override public int length() { return b.length(); }
    @Override public boolean onTextContextMenuItem(int id) {
        if (id != android.R.id.paste && id != android.R.id.pasteAsPlainText) return false;
        android.content.ClipData clip = context.getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
        if (clip == null) return false;
        b.append(clip.getItemAt(0).getText());
        return true;
    }
    @Override public String words() { String t = b.toString(); return t.isEmpty() && hint != null ? "[" + hint + "]" : t; }
}
