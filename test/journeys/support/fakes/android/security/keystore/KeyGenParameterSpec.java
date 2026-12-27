package android.security.keystore;
public class KeyGenParameterSpec implements java.security.spec.AlgorithmParameterSpec {
    final String alias;
    KeyGenParameterSpec(String a) { alias = a; }
    public String getKeystoreAlias() { return alias; }
    public static class Builder {
        final String alias;
        public Builder(String alias, int purposes) { this.alias = alias; }
        public Builder setKeySize(int s) { return this; }
        public Builder setBlockModes(String... m) { return this; }
        public Builder setEncryptionPaddings(String... p) { return this; }
        public Builder setUserAuthenticationRequired(boolean r) { return this; }
        public Builder setUserAuthenticationParameters(int timeout, int type) { return this; }
        public Builder setUserAuthenticationValidityDurationSeconds(int s) { return this; }
        public Builder setUnlockedDeviceRequired(boolean r) { return this; }
        public Builder setIsStrongBoxBacked(boolean s) { if (s) throw new StrongBoxUnavailableException(); return this; }
        public KeyGenParameterSpec build() { return new KeyGenParameterSpec(alias); }
    }
}
