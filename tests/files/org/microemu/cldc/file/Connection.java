package org.microemu.cldc.file;

import java.io.*;
import java.util.*;
import javax.microedition.io.file.FileConnection;

/** Fake phone files below build/card. Streams end with their connection, the strict reading of the specification. */
public class Connection implements org.microemu.microedition.io.ConnectionImplementation {
    public javax.microedition.io.Connection openConnection(String name,int mode,boolean timeouts) throws IOException {
        if(System.getProperty("test.denied")!=null) throw new SecurityException();
        if(!name.startsWith("file:///") || name.contains("..")) throw new IOException(name);
        final File file=new File("build/card/"+name.substring(8).replace(":",""));
        return new FileConnection() {
            private boolean closed;
            public Enumeration list() throws IOException {
                Vector out=new Vector();
                String[] names=file.list();
                Arrays.sort(names);
                for(String n:names) out.add(new File(file,n).isDirectory()?n+"/":n);
                return out.elements();
            }
            public boolean exists() { return file.exists(); }
            public boolean isDirectory() { return file.isDirectory(); }
            public long fileSize() {
                System.setProperty("test.opened",""+(Integer.getInteger("test.opened",0)+1));
                return file.length(); }
            public long lastModified() { return file.lastModified(); }
            public void close() { closed=true; }
            public InputStream openInputStream() throws IOException {
                return new FileInputStream(file) {
                    public int read(byte[] b,int off,int len) throws IOException {
                        if(closed) throw new IOException("closed");
                        return super.read(b,off,Math.min(len,7000));
                    }
                };
            }
            public DataInputStream openDataInputStream() throws IOException { return new DataInputStream(openInputStream()); }
            public long availableSize() { return file.getUsableSpace(); }
            public void mkdir() throws IOException { if(!file.mkdir()) throw new IOException(); }
            public void delete() throws IOException { if(!file.delete()) throw new IOException(); }
            public void create() throws IOException {
                int fail=Integer.getInteger("test.create",0);
                if(fail>0) { System.setProperty("test.create",""+(fail-1)); throw new IOException(); }
                if(!file.createNewFile()) throw new IOException();
            }
            public void rename(String name) throws IOException {
                if(!file.renameTo(new File(file.getParentFile(),name))) throw new IOException();
            }
            public OutputStream openOutputStream() throws IOException { return new FileOutputStream(file); }
            public DataOutputStream openDataOutputStream() throws IOException { throw new IOException(); }
        };
    }
}
