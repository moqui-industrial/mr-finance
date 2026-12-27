package android.os;
public class CancellationSignal {
    boolean canceled; Runnable listener;
    public void cancel() { if (canceled) return; canceled = true; if (listener != null) listener.run(); }
    public boolean isCanceled() { return canceled; }
    public void setOnCancelListener(Runnable r) { listener = r; }
}
