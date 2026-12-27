package android.text;
public class TextUtils {
    public static boolean equals(CharSequence a, CharSequence b) { return a == b || (a != null && b != null && a.toString().contentEquals(b)); }
    public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; }
}
