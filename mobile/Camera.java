import java.io.*;
import java.util.*;
import javax.microedition.io.Connector;
import javax.microedition.io.file.*;
import javax.microedition.rms.RecordStore;

/** Finds camera photos. Only this class touches the file API, so phones without it can still run the app. */
final class Camera {
    interface Owner extends Jpeg.Watch { void progress(String text,int percent); }

    /** URL without folder, and the line for the server: folder/name, bytes, seconds. */
    final Vector urls=new Vector(), lines=new Vector();
    final StringBuffer places=new StringBuffer();
    private final Owner owner;

    Camera(Owner owner) { this.owner=owner; }

    private static FileConnection open(String url) throws IOException {
        return (FileConnection)Connector.open(url,Connector.READ);
    }

    private static final String STORE="rh-camera";
    private boolean quick;
    /** Photos opened in this search. */
    private int opened;
    /** Lines of the last search by URL. Opening every photo takes long on a full card. */
    private Hashtable old=new Hashtable();

    static boolean possible() { return System.getProperty("microedition.io.file.FileConnection.version")!=null; }

    /** Quick trusts size and time of the last search for names that are still there. */
    void find(boolean quick) throws IOException {
        this.quick=quick;
        if(quick) remembered();
        search();
        boolean all=!owner.stopped();
        if(all?opened>0 || !quick || old.size()!=urls.size():opened>0) remember(all);
        old=null;
    }

    private void remembered() {
        try {
            RecordStore db=RecordStore.openRecordStore(STORE,true);
            try {
                if(db.getNumRecords()==0) return;
                DataInputStream in=new DataInputStream(new ByteArrayInputStream(db.getRecord(1)));
                for(int n=in.readInt();n>0;n--) { String url=in.readUTF(); old.put(url,in.readUTF()); }
            } finally { db.closeRecordStore(); }
        } catch(Exception unreadable) { old.clear(); }
    }

    /** An interrupted search keeps what is known about the photos it has not reached. */
    private void remember(boolean all) {
        try {
            Hashtable rest=new Hashtable();
            if(!all) {
                for(Enumeration e=old.keys();e.hasMoreElements();) { Object url=e.nextElement(); rest.put(url,old.get(url)); }
                for(int i=0;i<urls.size();i++) rest.remove(urls.elementAt(i));
            }
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(bytes);
            out.writeInt(urls.size()+rest.size());
            for(int i=0;i<urls.size();i++) { out.writeUTF((String)urls.elementAt(i)); out.writeUTF((String)lines.elementAt(i)); }
            for(Enumeration e=rest.keys();e.hasMoreElements();) { String url=(String)e.nextElement(); out.writeUTF(url); out.writeUTF((String)rest.get(url)); }
            RecordStore db=RecordStore.openRecordStore(STORE,true);
            try {
                if(db.getNumRecords()==0) db.addRecord(bytes.toByteArray(),0,bytes.size());
                else db.setRecord(1,bytes.toByteArray(),0,bytes.size());
            } finally { db.closeRecordStore(); }
        } catch(Exception full) {}
    }

    private void search() throws IOException {
        Vector roots=new Vector();
        for(Enumeration e=FileSystemRegistry.listRoots();e.hasMoreElements();) roots.addElement(e.nextElement());
        // The memory card usually comes last and holds most photos.
        for(int i=roots.size()-1;i>=0;i--) folder("file:///"+roots.elementAt(i)+"DCIM/","",0);
        String own=System.getProperty("fileconn.dir.photos");
        // Older folder of the camera. The other pictures in there are no photos of the owner.
        if(own!=null) {
            if(!own.endsWith("/")) own+="/";
            Vector names=names(own);
            for(int i=0;names!=null && i<names.size();i++) {
                String name=(String)names.elementAt(i);
                if(name.endsWith("/") && name.toLowerCase().startsWith("camera")) folder(own+name,name,1);
            }
        }
    }

    private Vector names(String url) throws IOException {
        FileConnection dir=null;
        try {
            dir=open(url);
            if(!dir.exists() || !dir.isDirectory()) return null;
            Vector out=new Vector();
            for(Enumeration e=dir.list();e.hasMoreElements();) out.addElement(e.nextElement());
            return out;
        } catch(IOException missing) { return null; }
        catch(IllegalArgumentException missing) { return null; }
        finally { if(dir!=null) dir.close(); }
    }

    private void folder(String url,String label,int depth) throws IOException {
        Vector names=names(url);
        if(names==null) return;
        places.append("\n"+url.substring(8));
        for(int i=names.size()-1;i>=0;i--) {
            if(owner.stopped()) return;
            String name=(String)names.elementAt(i);
            if(name.endsWith("/")) { if(depth<2) folder(url+name,name,depth+1); continue; }
            String lower=name.toLowerCase();
            if(!lower.endsWith(".jpg") && !lower.endsWith(".jpeg")) continue;
            String before=quick?(String)old.get(url+name):null;
            if(before!=null) { urls.addElement(url+name); lines.addElement(before); continue; }
            opened++;
            FileConnection file=null;
            try {
                file=open(url+name);
                long size=file.fileSize();
                if(size>0) {
                    urls.addElement(url+name);
                    lines.addElement(label+name+"\t"+size+"\t"+Math.max(0,file.lastModified()/1000));
                }
            } catch(IOException unreadable) {}
            finally { if(file!=null) file.close(); }
            // Closing the app in the middle must not cost everything.
            if(opened%50==0) remember(false);
            if(urls.size()%5==0) owner.progress("Suche Fotos …\n"+urls.size()+" gefunden",-1);
        }
    }

    /** Size and time right now. The search may have taken them from its memory. */
    String current(int i) throws IOException {
        String line=(String)lines.elementAt(i);
        FileConnection file=open((String)urls.elementAt(i));
        try {
            if(file.exists() && file.fileSize()>0)
                line=line.substring(0,line.indexOf('\t'))+"\t"+file.fileSize()+"\t"+Math.max(0,file.lastModified()/1000);
        } finally { file.close(); }
        lines.setElementAt(line,i);
        return line;
    }

    /** Deletes a photo if it is still the one that was uploaded. */
    static boolean delete(String url,String line) throws IOException {
        FileConnection file=(FileConnection)Connector.open(url,Connector.READ_WRITE);
        try {
            if(!file.exists() || !line.endsWith("\t"+file.fileSize()+"\t"+Math.max(0,file.lastModified()/1000))) return false;
            file.delete();
            return true;
        } finally { file.close(); }
    }

    private FileConnection photo;

    InputStream read(String url) throws IOException {
        photo=open(url);
        return photo.openInputStream();
    }

    /** Only after reading, because some phones end the stream together with the file. */
    void close() {
        if(photo!=null) try { photo.close(); } catch(IOException ignored) {}
        photo=null;
    }
}
