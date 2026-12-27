package android.hardware.biometrics;

import android.os.CancellationSignal;
import java.util.concurrent.Executor;
import javax.crypto.Cipher;
import fake.Device;

/** The screen lock prompt. A step answers it: succeed() as after the PIN, fail() as after Cancel. */
public class BiometricPrompt {
    public static final int BIOMETRIC_ERROR_CANCELED = 5, BIOMETRIC_ERROR_USER_CANCELED = 10;
    public static class CryptoObject { final Cipher cipher; public CryptoObject(Cipher c) { cipher = c; } public Cipher getCipher() { return cipher; } }
    public static class AuthenticationResult { final CryptoObject crypto; AuthenticationResult(CryptoObject c) { crypto = c; } public CryptoObject getCryptoObject() { return crypto; } }
    public abstract static class AuthenticationCallback {
        public void onAuthenticationError(int code, CharSequence message) {}
        public void onAuthenticationSucceeded(AuthenticationResult result) {}
    }
    public static class Builder {
        CharSequence title; int authenticators;
        public Builder(android.content.Context c) {}
        public Builder setTitle(CharSequence t) { title = t; return this; }
        public Builder setAllowedAuthenticators(int a) { authenticators = a; return this; }
        public BiometricPrompt build() { return new BiometricPrompt(title, authenticators); }
    }
    public final CharSequence title; public final int authenticators;
    CryptoObject crypto; Executor executor; AuthenticationCallback callback; boolean done;
    BiometricPrompt(CharSequence t, int a) { title = t; authenticators = a; }
    public void authenticate(CryptoObject crypto, CancellationSignal signal, Executor executor, AuthenticationCallback callback) {
        this.crypto = crypto; this.executor = executor; this.callback = callback;
        Device.now.prompt = this;
        signal.setOnCancelListener(() -> finish(() -> callback.onAuthenticationError(BIOMETRIC_ERROR_CANCELED, "Authentication canceled")));
    }
    void finish(Runnable r) {
        if (done) return;
        done = true;
        if (Device.now.prompt == this) Device.now.prompt = null;
        executor.execute(r);
    }
    public boolean open() { return !done; }
    public void succeed() { finish(() -> callback.onAuthenticationSucceeded(new AuthenticationResult(crypto))); }
    public void fail(CharSequence message) { finish(() -> callback.onAuthenticationError(BIOMETRIC_ERROR_USER_CANCELED, message)); }
}
