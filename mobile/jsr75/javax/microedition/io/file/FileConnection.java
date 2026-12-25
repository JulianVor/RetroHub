package javax.microedition.io.file;
import java.io.IOException;
import java.util.Enumeration;
import javax.microedition.io.StreamConnection;
/** Compile-time signature only. */
public interface FileConnection extends StreamConnection {
    Enumeration list() throws IOException;
    boolean exists();
    boolean isDirectory();
    long fileSize() throws IOException;
    long lastModified();
    long availableSize();
    void mkdir() throws IOException;
    void create() throws IOException;
    void rename(String name) throws IOException;
    void delete() throws IOException;
}
