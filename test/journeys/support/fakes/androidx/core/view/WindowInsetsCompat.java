package androidx.core.view;
public class WindowInsetsCompat {
    public static final class Type { public static int systemBars() { return 7; } public static int ime() { return 8; } }
    public androidx.core.graphics.Insets getInsets(int types) { return new androidx.core.graphics.Insets(); }
}
