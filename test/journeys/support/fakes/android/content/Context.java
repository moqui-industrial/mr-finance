package android.content;

import android.content.pm.ApplicationInfo;
import android.content.res.Resources;
import fake.Device;
import java.io.File;
import java.util.concurrent.Executor;

/** A context of the fake phone: its services, storage, preferences and started activities. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    private final ApplicationInfo info = new ApplicationInfo();
    public Context getApplicationContext() { return this; }
    public String getPackageName() { return "org.moqui.mrfinance"; }
    public ApplicationInfo getApplicationInfo() { return info; }
    @SuppressWarnings("unchecked")
    public <T> T getSystemService(Class<T> type) {
        if (type == android.app.KeyguardManager.class) return (T) new android.app.KeyguardManager();
        if (type == ClipboardManager.class) return (T) new ClipboardManager();
        return null;
    }
    public SharedPreferences getSharedPreferences(String name, int mode) { return new SharedPreferences(name); }
    public void startActivity(Intent intent) {
        if (!Device.now.browsers) throw new ActivityNotFoundException("No browser");
        Device.now.started.add(intent);
    }
    public Resources getResources() { return Resources.INSTANCE; }
    public Executor getMainExecutor() { return Device.now::post; }
    public File getFilesDir() { File f = new File(Device.now.storage(), "files"); f.mkdirs(); return f; }
    public File getNoBackupFilesDir() { File f = new File(Device.now.storage(), "no_backup"); f.mkdirs(); return f; }
    public android.content.res.TypedArray obtainStyledAttributes(int[] attrs) { return new android.content.res.TypedArray(); }
    public final android.graphics.drawable.Drawable getDrawable(int id) { return new android.graphics.drawable.ColorDrawable(0); }
}
