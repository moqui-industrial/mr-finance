package android.os;
public class Handler {
    public Handler() {}
    public Handler(Looper l) {}
    public boolean post(Runnable r) { fake.Device.now.post(r); return true; }
    public boolean postDelayed(Runnable r, long ms) { fake.Device.now.postDelayed(r, ms); return true; }
}
