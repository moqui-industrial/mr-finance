package android.app;
import android.content.Intent;
import fake.Device;
public class KeyguardManager {
    /** The Android 10 confirmation screen. */
    public static final class Confirm extends Intent { public final CharSequence title, description; Confirm(CharSequence t, CharSequence d) { super("android.app.action.CONFIRM_DEVICE_CREDENTIAL", null); title = t; description = d; } }
    public boolean isDeviceSecure() { return Device.now.secure; }
    public Intent createConfirmDeviceCredentialIntent(CharSequence title, CharSequence description) { return new Confirm(title, description); }
}
