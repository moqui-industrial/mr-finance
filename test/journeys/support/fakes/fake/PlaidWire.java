package fake;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.function.BiFunction;
import javax.net.ssl.HttpsURLConnection;

/**
 * Routes every https request of the JVM to the fake Plaid of the running step: the system property map entry
 * "journey.plaid", a BiFunction of (path, request JSON) to {status, response JSON}. It throws UncheckedIOException
 * for a network failure. With no fake Plaid, a request fails: no step reaches the network.
 * Installed once per JVM by journeys.Journey.
 */
public final class PlaidWire implements URLStreamHandlerFactory {
    public URLStreamHandler createURLStreamHandler(String protocol) {
        if (!protocol.equals("https") && !protocol.equals("http")) return null;
        return new URLStreamHandler() {
            protected URLConnection openConnection(URL u) { return new Call(u); }
            protected URLConnection openConnection(URL u, Proxy p) { return new Call(u); }
        };
    }
    static final class Call extends HttpsURLConnection {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        String[] answer;
        Call(URL u) { super(u); }
        @SuppressWarnings("unchecked")
        void send() throws IOException {
            if (answer != null) return;
            Object server = System.getProperties().get("journey.plaid");
            if (server == null) throw new ConnectException("No network in a journey");
            String host = url.getHost();
            if (!host.equals("production.plaid.com")) throw new ConnectException("Only production.plaid.com is faked: " + host);
            try {
                answer = ((BiFunction<String, String, String[]>) server).apply(url.getPath().substring(1), body.toString(StandardCharsets.UTF_8));
            } catch (UncheckedIOException e) { throw e.getCause(); }
        }
        public void connect() {}
        public void disconnect() {}
        public boolean usingProxy() { return false; }
        public OutputStream getOutputStream() { return body; }
        public int getResponseCode() throws IOException { send(); return Integer.parseInt(answer[0]); }
        public InputStream getInputStream() throws IOException {
            send();
            if (!answer[0].equals("200")) throw new IOException("HTTP " + answer[0]);
            return new ByteArrayInputStream(answer[1].getBytes(StandardCharsets.UTF_8));
        }
        public InputStream getErrorStream() {
            return answer == null || answer[0].equals("200") ? null : new ByteArrayInputStream(answer[1].getBytes(StandardCharsets.UTF_8));
        }
        public String getCipherSuite() { return "TLS_AES_128_GCM_SHA256"; }
        public java.security.cert.Certificate[] getLocalCertificates() { return null; }
        public java.security.cert.Certificate[] getServerCertificates() { return null; }
    }
}
