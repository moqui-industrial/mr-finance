package org.moqui.finance.privatebooks;
import java.nio.file.*;
import java.security.*;
import java.security.spec.*;
import javax.crypto.*;
import java.util.Arrays;

public class PacketTest {
    static byte[] read(String path) throws Exception { return Files.readAllBytes(Paths.get(path)); }
    public static void main(String[] args) throws Exception {
        byte[] pub=read("desktop"), first=read("one"), next=read("two");
        PrivateKey key=KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(read("rsa")));
        Cipher rsa=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        rsa.init(Cipher.DECRYPT_MODE,key,Packet.OAEP);
        Packet p=new Packet(first,pub);
        p.follows(null,pub);
        if(!Arrays.equals(p.open(rsa),read("plain"))) throw new AssertionError();
        new Packet(next,pub).follows(first,pub);
        try {p.follows(first,pub); throw new AssertionError();} catch(SignatureException expected){}
        try {new Packet(next,pub).follows(null,pub); throw new AssertionError();} catch(SignatureException expected){}
        next[next.length-1]^=1;
        try {new Packet(next,pub); throw new AssertionError();} catch(SignatureException expected){}
    }
}
