package android.security.keystore;
public abstract class KeyProperties {
    public static final int PURPOSE_ENCRYPT = 1, PURPOSE_DECRYPT = 2, AUTH_BIOMETRIC_STRONG = 2, AUTH_DEVICE_CREDENTIAL = 1;
    public static final int SECURITY_LEVEL_TRUSTED_ENVIRONMENT = 1, SECURITY_LEVEL_STRONGBOX = 2;
    public static final String BLOCK_MODE_GCM = "GCM", ENCRYPTION_PADDING_NONE = "NoPadding";
}
