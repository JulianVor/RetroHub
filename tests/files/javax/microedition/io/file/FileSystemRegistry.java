package javax.microedition.io.file;

public class FileSystemRegistry {
    public static java.util.Enumeration listRoots() {
        return new java.util.Vector(java.util.Arrays.asList("c:/","e:/")).elements();
    }
}
