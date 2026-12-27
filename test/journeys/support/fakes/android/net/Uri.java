package android.net;
public class Uri {
    final String s;
    Uri(String s) { this.s = s; }
    public static Uri parse(String s) { return new Uri(s); }
    @Override public String toString() { return s; }
}
