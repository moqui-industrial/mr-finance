package android.content;
import fake.Device;
public class ClipboardManager {
    public ClipData getPrimaryClip() { return Device.now.clipboard == null ? null : new ClipData(Device.now.clipboard); }
    public void setPrimaryClip(ClipData c) { Device.now.clipboard = c.getItemAt(0).getText(); }
    public void clearPrimaryClip() { Device.now.clipboard = null; }
}
