package android.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

public class TextView extends android.view.View {
    public interface OnEditorActionListener { boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event); }
    CharSequence text = "", hint, error; float textSize; int color, gravity, maxLines, inputType, imeOptions, minLines, minHeight;
    Typeface typeface; boolean allCaps = true, selectable, singleLine; OnEditorActionListener editorAction;
    public TextView(Context c) { super(c); }
    public CharSequence getText() { return text; }
    public void setText(CharSequence t) { text = t == null ? "" : t; }
    public int length() { return text.length(); }
    public void setTextSize(float s) { textSize = s; }
    public float getTextSize() { return textSize; }
    public void setTextColor(int c) { color = c; }
    public int getCurrentTextColor() { return color; }
    public void setGravity(int g) { gravity = g; }
    public int getGravity() { return gravity; }
    public void setTypeface(Typeface t) { typeface = t; }
    public void setTypeface(Typeface t, int style) { typeface = t; }
    public Typeface getTypeface() { return typeface; }
    public void setHint(CharSequence h) { hint = h; }
    public CharSequence getHint() { return hint; }
    public void setError(CharSequence e) { error = e; }
    public CharSequence getError() { return error; }
    public void setAllCaps(boolean b) { allCaps = b; }
    public boolean isAllCaps() { return allCaps; }
    public void setMaxLines(int m) { maxLines = m; }
    public int getMaxLines() { return maxLines; }
    public void setMinLines(int m) { minLines = m; }
    public int getMinLines() { return minLines; }
    public void setMinWidth(int w) {}
    public int getMinWidth() { return 0; }
    public void setMinHeight(int h) { minHeight = h; }
    public int getMinHeight() { return minHeight; }
    public void setTextIsSelectable(boolean b) { selectable = b; }
    public void setSingleLine() { singleLine = true; }
    public void setSingleLine(boolean b) { singleLine = b; }
    public boolean isSingleLine() { return singleLine; }
    public void setInputType(int t) { inputType = t; }
    public int getInputType() { return inputType; }
    public void setImeOptions(int o) { imeOptions = o; }
    public int getImeOptions() { return imeOptions; }
    public void setCompoundDrawables(Drawable l, Drawable t, Drawable r, Drawable b) {}
    public void setAutoSizeTextTypeUniformWithConfiguration(int min, int max, int step, int unit) {}
    public void setOnEditorActionListener(OnEditorActionListener l) { editorAction = l; }
    public boolean onEditorAction(int id) { return editorAction != null && editorAction.onEditorAction(this, id, null); }
    public boolean onTextContextMenuItem(int id) { return false; }
    @Override public String words() {
        String t = text == null ? "" : text.toString();
        String d = super.words();
        return d.isEmpty() || d.equals(t) ? t : (t.isEmpty() ? d : t + " (" + d + ")");
    }
}
