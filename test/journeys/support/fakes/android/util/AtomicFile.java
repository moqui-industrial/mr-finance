package android.util;
import fake.Device;
import java.io.*;
import java.nio.file.*;
/** Android's AtomicFile: a write goes to a new file and replaces the old one only when it finishes. */
public class AtomicFile {
    final File base, fresh;
    public AtomicFile(File base) { this.base = base; this.fresh = new File(base.getPath() + ".new"); }
    public File getBaseFile() { return base; }
    public void delete() { base.delete(); fresh.delete(); }
    public FileOutputStream startWrite() throws IOException {
        if (Device.now.failWrites) throw new IOException("No space left on device");
        return new FileOutputStream(fresh);
    }
    public void finishWrite(FileOutputStream out) {
        try { out.close(); Files.move(fresh.toPath(), base.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }
    public void failWrite(FileOutputStream out) { try { out.close(); } catch (IOException ignored) {} fresh.delete(); }
    public byte[] readFully() throws IOException { return Files.readAllBytes(base.toPath()); }
}
