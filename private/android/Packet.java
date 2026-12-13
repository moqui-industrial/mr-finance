package org.moqui.finance.privatebooks;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

final class Packet {
    static final int LIMIT = 32 * 1024 * 1024;
    static final String FIRST = "0000000000000000000000000000000000000000000000000000000000000000";
    static final OAEPParameterSpec OAEP = new OAEPParameterSpec("SHA-256", "MGF1",
            MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT);
    final long number;
    final String previous;
    final byte[] header, wrapped, encrypted;

    static String digest(byte[] bytes) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes))
            s.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return s.toString();
    }

    Packet(byte[] data, byte[] desktop) throws Exception {
        if (data.length < 400 || data.length > LIMIT) throw new SignatureException();
        int start = (data[1] & 255) + 2;
        Signature verify = Signature.getInstance("SHA256withECDSA");
        verify.initVerify(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(desktop)));
        verify.update(data, start, data.length - start);
        if (!verify.verify(data, 0, start)) throw new SignatureException();
        int pos = start;
        for (int lines = 0; lines < 3; pos++) {
            if (pos >= start + 90) throw new SignatureException();
            if (data[pos] == '\n') lines++;
        }
        header = Arrays.copyOfRange(data, start, pos);
        String[] fields = new String(header, StandardCharsets.US_ASCII).split("\n");
        if (!"MF1".equals(fields[0])) throw new SignatureException();
        number = Long.parseLong(fields[1]);
        previous = fields[2];
        wrapped = Arrays.copyOfRange(data, pos, pos + 256);
        encrypted = Arrays.copyOfRange(data, pos + 256, data.length);
    }

    void follows(byte[] prior, byte[] desktop) throws Exception {
        long expected = prior == null ? 1 : new Packet(prior, desktop).number + 1;
        if (expected != number || !previous.equals(prior == null ? FIRST : digest(prior)))
            throw new SignatureException();
    }

    byte[] open(Cipher rsa) throws Exception {
        byte[] key = rsa.doFinal(wrapped);
        try {
            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                     new GCMParameterSpec(128, encrypted, 0, 12));
            aes.updateAAD(header);
            return aes.doFinal(encrypted, 12, encrypted.length - 12);
        } finally { Arrays.fill(key, (byte)0); }
    }
}
