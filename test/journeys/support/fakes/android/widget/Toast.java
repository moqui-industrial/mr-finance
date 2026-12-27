package android.widget;
public class Toast {
    public static final int LENGTH_SHORT = 0, LENGTH_LONG = 1;
    final CharSequence text;
    Toast(CharSequence t) { text = t; }
    public static Toast makeText(android.content.Context c, CharSequence text, int d) { return new Toast(text); }
    public void show() { fake.Device.now.toasts.add(text.toString()); }
}
