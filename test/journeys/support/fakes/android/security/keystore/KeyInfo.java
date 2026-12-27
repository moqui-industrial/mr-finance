package android.security.keystore;
/** Key facts as a phone with a trusted execution environment reports them. */
public class KeyInfo implements java.security.spec.KeySpec {
    final boolean hardware;
    public KeyInfo(boolean hardware) { this.hardware = hardware; }
    public int getSecurityLevel() { return KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT; }
    public boolean isInsideSecureHardware() { return hardware; }
    public boolean isUserAuthenticationRequired() { return true; }
    public boolean isUserAuthenticationRequirementEnforcedBySecureHardware() { return true; }
    public int getKeySize() { return 256; }
    public int getUserAuthenticationValidityDurationSeconds() { return 0; }
}
