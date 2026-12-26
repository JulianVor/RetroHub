import java.io.*;
import java.util.*;
import javax.microedition.io.Connector;
import javax.microedition.io.file.*;
import javax.microedition.rms.*;

/** RMS holds only the index and bookmarks. Audio goes to a dedicated music folder. */
final class PodcastFiles {
    private static final String DB="rh-podcasts";
    final String host;
    final Vector tracks=new Vector();

    PodcastFiles(String host) { this.host=host; }

    static final class Track {
        String id,title,show,date,url="";
        int seconds,record;
        boolean dirty;
        volatile javax.microedition.lcdui.Image image;
        boolean tried;
        String showTag;
        int slot;
        String status() {
            return seconds<0?"Gehört":seconds==0?"Offen":"Weiter bei "+clock(seconds);
        }
    }

    static String clock(int seconds) {
        return seconds/60+":"+(seconds%60<10?"0":"")+seconds%60;
    }

    void load() throws Exception {
        RecordStore db=RecordStore.openRecordStore(DB,true);
        try {
            RecordEnumeration all=db.enumerateRecords(null,null,false);
            while(all.hasNextElement()) {
                int id=all.nextRecordId();
                DataInputStream in=new DataInputStream(new ByteArrayInputStream(db.getRecord(id)));
                if(!host.equals(in.readUTF())) continue;
                Track t=new Track();
                t.record=id;
                t.id=in.readUTF(); t.show=in.readUTF(); t.title=in.readUTF();
                t.date=in.readUTF(); t.url=in.readUTF();
                t.seconds=in.readInt(); t.dirty=in.readBoolean();
                tracks.addElement(t);
            }
            all.destroy();
        } finally { db.closeRecordStore(); }
    }

    Track recent() {
        Track last=null;
        String id="";
        try {
            RecordStore db=RecordStore.openRecordStore("rh-recent",false);
            try { id=new String(db.getRecord(1),"UTF-8"); }
            finally { db.closeRecordStore(); }
        } catch(Exception ignored) {}
        for(int i=0;i<tracks.size();i++) {
            Track t=(Track)tracks.elementAt(i);
            if(t.url.length()==0 || t.seconds<=0) continue;
            if(id.equals(t.id)) return t;
            last=t;
        }
        return last;
    }

    void markRecent(Track t) {
        try {
            RecordStore db=RecordStore.openRecordStore("rh-recent",true);
            try {
                byte[] data=t.id.getBytes("UTF-8");
                if(db.getNumRecords()==0) db.addRecord(data,0,data.length);
                else db.setRecord(1,data,0,data.length);
            } finally { db.closeRecordStore(); }
        } catch(Exception ignored) {}
    }

    Track find(String id) {
        for(int i=0;i<tracks.size();i++) {
            Track t=(Track)tracks.elementAt(i);
            if(id.equals(t.id)) return t;
        }
        return null;
    }

    synchronized void save(Track t) throws Exception {
        RecordStore db=RecordStore.openRecordStore(DB,true);
        try {
            if(t.url.length()==0 && !t.dirty) {
                if(t.record!=0) db.deleteRecord(t.record);
                t.record=0;
                tracks.removeElement(t);
                return;
            }
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(buf);
            out.writeUTF(host); out.writeUTF(t.id); out.writeUTF(t.show); out.writeUTF(t.title);
            out.writeUTF(t.date); out.writeUTF(t.url);
            out.writeInt(t.seconds); out.writeBoolean(t.dirty);
            byte[] data=buf.toByteArray();
            if(t.record==0) {
                t.record=db.addRecord(data,0,data.length);
                tracks.addElement(t);
            } else db.setRecord(t.record,data,0,data.length);
        } finally { db.closeRecordStore(); }
    }

    void flush(DeviceLink link) throws Exception {
        for(int i=tracks.size()-1;i>=0;i--) {
            Track t=(Track)tracks.elementAt(i);
            if(!t.dirty) continue;
            String answer=link.send("pod pos "+t.id+" "+t.seconds);
            if(!"OK".equals(answer) && !"OLD".equals(answer)) throw new IOException("Abgleich fehlgeschlagen");
            t.dirty=false;
            save(t);
        }
    }

    private static FileConnection open(String url) throws IOException {
        return (FileConnection)Connector.open(url,Connector.READ_WRITE);
    }

    private static void folder(String url) throws IOException {
        FileConnection dir=open(url);
        try { if(!dir.exists()) dir.mkdir(); }
        finally { dir.close(); }
    }

    private static String directory() throws IOException {
        String root=System.getProperty("fileconn.dir.music");
        for(Enumeration e=FileSystemRegistry.listRoots();e.hasMoreElements();) {
            String name=(String)e.nextElement();
            if("e:/".equals(name.toLowerCase())) root="file:///"+name+"Music/";
        }
        if(root==null) throw new IOException("Kein Musikordner");
        if(!root.endsWith("/")) root+="/";
        folder(root);
        folder(root+"RetroHub/");
        return root+"RetroHub/";
    }

    static byte[] cover(Track t,byte[] data) {
        boolean show=t.showTag!=null;
        if(!show && t.url.length()==0) return null;
        // Reuse at most one slot per subscription position. Check the tag after reordering.
        String name=show?"rh-show-"+t.slot:"rh-art-"+t.id;
        try {
            RecordStore db=RecordStore.openRecordStore(name,data!=null);
            try {
                if(data==null) {
                    byte[] raw=db.getRecord(1);
                    if(!show) return raw;
                    DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw));
                    if(!t.showTag.equals(in.readUTF())) return null;
                    byte[] png=new byte[in.available()];
                    in.readFully(png);
                    return png;
                }
                if(show) {
                    ByteArrayOutputStream buf=new ByteArrayOutputStream();
                    DataOutputStream out=new DataOutputStream(buf);
                    out.writeUTF(t.showTag);
                    out.write(data);
                    data=buf.toByteArray();
                }
                if(db.getNumRecords()==0) db.addRecord(data,0,data.length);
                else db.setRecord(1,data,0,data.length);
            } finally { db.closeRecordStore(); }
        } catch(Exception optional) {}
        return null;
    }

    void remove(Track t) throws Exception {
        FileConnection file=open(t.url);
        try { if(file.exists()) file.delete(); }
        finally { file.close(); }
        try { RecordStore.deleteRecordStore("rh-art-"+t.id); } catch(Exception optional) {}
        t.url="";
        save(t);
    }

    private static String name(Track t) {
        String title=t.show+"-"+t.title;
        StringBuffer s=new StringBuffer();
        for(int i=0;i<title.length() && i<42;i++) {
            char c=title.charAt(i);
            s.append(c>='A' && c<='Z' || c>='a' && c<='z' || c>='0' && c<='9'?c:'-');
        }
        return s.toString()+"-"+t.id+".mp3";
    }

    void download(Track t,DeviceLink link,PhotoSync wifi,Podcasts ui) throws Exception {
        if(!wifi.connected()) throw new IOException("Kein WLAN erkannt.");
        if(ui.cancelled) return;
        String dir=directory(),name=name(t);
        String url=dir+name;
        FileConnection existing=open(url);
        try {
            if(existing.exists()) {
                t.url=url;
                save(t);
                return;
            }
        } finally { existing.close(); }
        String reply=link.send("pod audio "+t.id);
        if(!reply.startsWith("A") || reply.length()!=25) throw new IOException("Folge neu laden.");
        String token=reply.substring(1);
        FileConnection file=open(dir+t.id+".part");
        boolean created=false;
        try {
            if(file.exists()) file.delete();
            file.create();
            created=true;
            OutputStream out=file.openOutputStream();
            int offset=0,total=0;
            long check=System.currentTimeMillis();
            try {
                while(!ui.cancelled && (total==0 || offset<total)) {
                    if(System.currentTimeMillis()-check>15000) {
                        if(!wifi.still()) throw new IOException("WLAN verloren.");
                        check=System.currentTimeMillis();
                    }
                    long start=System.currentTimeMillis();
                    byte[] data=link.podcast(token,offset);
                    if(data.length==4 && "WAIT".equals(new String(data,"UTF-8"))) {
                        Thread.sleep(1000);
                        continue;
                    }
                    if(data.length<8 || data[0]!='M' || data[1]!='P' || data[2]!='3')
                        throw new IOException("MP3 nicht verfügbar.");
                    int size=new DataInputStream(new ByteArrayInputStream(data,3,4)).readInt();
                    if(size<=0 || size>209715200 || total!=0 && size!=total || offset+data.length-7>size)
                        throw new IOException("Größe ungültig");
                    if(total==0 && file.availableSize()<size+1048576) throw new IOException("Speicher voll.");
                    total=size;
                    out.write(data,7,data.length-7);
                    offset+=data.length-7;
                    ui.progress(offset,total);
                    long wait=100-(System.currentTimeMillis()-start);
                    if(wait>0) Thread.sleep(wait);
                }
            } finally { out.close(); }
            if(ui.cancelled) return;
            file.rename(name);
            created=false;
            t.url=url;
            save(t);
        } finally {
            try { if(created) file.delete(); } finally { file.close(); }
        }
    }
}
