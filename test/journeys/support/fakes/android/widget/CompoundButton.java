package android.widget;
public class CompoundButton extends Button {
    boolean checked;
    public CompoundButton(android.content.Context c) { super(c); }
    public boolean isChecked() { return checked; }
    public void setChecked(boolean c) { checked = c; }
    @Override public boolean performClick() { if (!isEnabled()) return false; checked = !checked; return true; }
    @Override public String words() { return (checked ? "[x] " : "[ ] ") + super.words(); }
}
