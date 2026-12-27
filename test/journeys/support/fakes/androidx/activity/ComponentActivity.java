package androidx.activity;

import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContract;
import fake.Device;

public class ComponentActivity extends android.app.Activity implements androidx.lifecycle.LifecycleOwner {
    private final OnBackPressedDispatcher back = new OnBackPressedDispatcher();
    public final OnBackPressedDispatcher getOnBackPressedDispatcher() { return back; }
    /** A launch records {launcher, input} on the device. A step answers it with launcher.answer(result). */
    public final <I, O> ActivityResultLauncher<I> registerForActivityResult(ActivityResultContract<I, O> contract, ActivityResultCallback<O> callback) {
        return new ActivityResultLauncher<I>() {
            public void launch(I input) { synchronized (Device.now.launches) { Device.now.launches.add(new Object[]{this, input}); } }
            @SuppressWarnings("unchecked")
            public void answer(Object result) { callback.onActivityResult((O) result); }
        };
    }
}
