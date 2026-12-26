import java.io.*;
import java.util.*;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.lcdui.Image;
import javax.microedition.rms.*;

/** Offline maps: the list lives in RMS, the pictures as blocks of 4 x 4 tiles on the memory card. */
final class MapStore {
    static final int BLOCK=4, HEAD=4*BLOCK*BLOCK, ENTRY=13, NAMES=7<<28;

    static final class Area {
        String id,name,version="",url="";
        int x,y,radius,micro,max;
        int viewX,viewY,viewZoom;
        /** Block key to its 13 byte index entry. */
        final Hashtable have=new Hashtable();
        int record,bytes;
        // Only known after asking the server.
        String serverState,serverVersion="";
        int serverBytes;

        boolean usable() { return have.size()>1; }
        boolean fresh() { return "ready".equals(serverState) && !serverVersion.equals(version); }
        /** Pixels at zoom 16 from the centre to the edge. */
        int reach() { return (int)(radius*1000000000L/Math.max(1,micro)); }

        void count() {
            bytes=0;
            max=0;
            for(Enumeration e=have.elements();e.hasMoreElements();) {
                byte[] b=(byte[])e.nextElement();
                bytes+=number(b,9);
                if(b[0]>max) max=b[0];
            }
        }
    }

    final Vector areas=new Vector();

    static int number(byte[] b,int at) {
        return (b[at]&255)<<24|(b[at+1]&255)<<16|(b[at+2]&255)<<8|b[at+3]&255;
    }

    static Integer key(int zoom,int x,int y) {
        return new Integer(zoom==0?NAMES:zoom-10<<28|x<<14|y);
    }

    private static Integer key(byte[] e) {
        return key(e[0],(e[1]&255)<<8|e[2]&255,(e[3]&255)<<8|e[4]&255);
    }

    static String file(int zoom,int x,int y) { return zoom+"-"+x+"-"+y+".rhm"; }

    private static String file(byte[] e) {
        return file(e[0],(e[1]&255)<<8|e[2]&255,(e[3]&255)<<8|e[4]&255);
    }

    static String size(int bytes) {
        int tenth=(bytes+50000)/100000;
        return tenth/10+","+tenth%10+" MB";
    }

    Area find(String id) {
        for(int i=0;i<areas.size();i++) if(((Area)areas.elementAt(i)).id.equals(id)) return (Area)areas.elementAt(i);
        return null;
    }

    void load() throws Exception {
        areas.removeAllElements();
        RecordStore db=RecordStore.openRecordStore("rh-maps",true);
        try {
            RecordEnumeration all=db.enumerateRecords(null,null,false);
            while(all.hasNextElement()) {
                int id=all.nextRecordId();
                try {
                    DataInputStream in=new DataInputStream(new ByteArrayInputStream(db.getRecord(id)));
                    Area a=new Area();
                    a.record=id;
                    a.id=in.readUTF(); a.name=in.readUTF(); a.version=in.readUTF(); a.url=in.readUTF();
                    a.x=in.readInt(); a.y=in.readInt(); a.radius=in.readInt(); a.micro=in.readInt();
                    a.viewX=in.readInt(); a.viewY=in.readInt(); a.viewZoom=in.readInt();
                    for(int n=in.readInt();n>0;n--) {
                        byte[] e=new byte[ENTRY];
                        in.readFully(e);
                        a.have.put(key(e),e);
                    }
                    a.count();
                    areas.addElement(a);
                } catch(IOException damaged) {}
            }
            all.destroy();
        } finally { db.closeRecordStore(); }
    }

    synchronized void save(Area a) throws Exception {
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(buf);
        out.writeUTF(a.id); out.writeUTF(a.name); out.writeUTF(a.version); out.writeUTF(a.url);
        out.writeInt(a.x); out.writeInt(a.y); out.writeInt(a.radius); out.writeInt(a.micro);
        out.writeInt(a.viewX); out.writeInt(a.viewY); out.writeInt(a.viewZoom);
        out.writeInt(a.have.size());
        for(Enumeration e=a.have.elements();e.hasMoreElements();) out.write((byte[])e.nextElement());
        byte[] data=buf.toByteArray();
        RecordStore db=RecordStore.openRecordStore("rh-maps",true);
        try {
            if(a.record==0) a.record=db.addRecord(data,0,data.length);
            else db.setRecord(a.record,data,0,data.length);
        } finally { db.closeRecordStore(); }
    }

    /** Merges the server's list. Maps that only exist on the phone stay. */
    void merge(String reply) throws IOException {
        if(reply.length()==0 || reply.charAt(0)!='K') throw new IOException("Kartenliste nicht verfügbar.");
        for(int i=areas.size()-1;i>=0;i--) {
            Area a=(Area)areas.elementAt(i);
            a.serverState=null;
            if(a.record==0) areas.removeElementAt(i);
        }
        String[] lines=PhonePlanner.split(reply,'\n');
        for(int i=1;i<lines.length;i++) {
            String[] f=PhonePlanner.split(lines[i],'\t');
            if(f.length<5) continue;
            Area a=find(f[0]);
            if(a==null) { a=new Area(); a.id=f[0]; areas.addElement(a); }
            a.name=f[1]; a.serverState=f[2]; a.serverVersion=f[3]; a.serverBytes=Integer.parseInt(f[4]);
        }
    }

    // ---- memory card

    private static void delete(String url) throws IOException {
        FileConnection f=PodcastFiles.open(url);
        try { if(f.exists()) f.delete(); } finally { f.close(); }
    }

    void remove(Area a,Maps ui) throws Exception {
        int n=0,all=Math.max(1,a.have.size());
        a.version="";
        for(Enumeration e=a.have.elements();e.hasMoreElements();) {
            delete(a.url+file((byte[])e.nextElement()));
            ui.progress(100*++n/all,"Lösche "+a.name);
        }
        try { delete(a.url); } catch(IOException notEmpty) {}
        RecordStore db=RecordStore.openRecordStore("rh-maps",true);
        try { if(a.record!=0) db.deleteRecord(a.record); } finally { db.closeRecordStore(); }
        a.record=0;
        a.have.clear();
        a.count();
        if(!"ready".equals(a.serverState)) areas.removeElement(a);
    }

    private static String refusal(byte[] data) throws IOException {
        return data.length>2 && data[0]=='E' && data[1]=='\t'?new String(data,2,data.length-2,"UTF-8"):"Antwort nicht lesbar.";
    }

    /** Fetches only blocks that are new or changed. An interrupted download continues later. */
    void download(Area a,DeviceLink link,PhotoSync wifi,Maps ui) throws Exception {
        if(!wifi.connected()) throw new IOException("Kein WLAN erkannt. Karten werden nur im WLAN geladen.");
        byte[] raw=link.fetch("map list "+a.id);
        if(raw.length<29 || raw[0]!='K' || raw[1]!='A' || raw[2]!='R') throw new IOException(refusal(raw));
        String version=new String(raw,3,8,"UTF-8");
        DataInputStream head=new DataInputStream(new ByteArrayInputStream(raw,11,raw.length-11));
        a.x=head.readInt(); a.y=head.readInt(); a.radius=head.readUnsignedShort(); a.micro=head.readInt();
        a.name=head.readUTF();
        int count=head.available()/ENTRY,first=raw.length-count*ENTRY,total=0,done=0;
        boolean[] need=new boolean[count];
        byte[][] entries=new byte[count][ENTRY];
        for(int i=0;i<count;i++) {
            byte[] e=entries[i];
            head.readFully(e);
            byte[] old=(byte[])a.have.get(key(e));
            need[i]=old==null || !same(old,e);
            if(need[i]) total+=number(e,9);
        }
        if(a.url.length()==0) {
            String dir=PodcastFiles.directory()+"maps/";
            PodcastFiles.folder(dir);
            dir+=a.id+"/";
            PodcastFiles.folder(dir);
            a.url=dir;
        }
        FileConnection room=PodcastFiles.open(a.url);
        try {
            long free=room.availableSize();
            if(free>=0 && free<total+2000000L) throw new IOException("Zu wenig Platz. Die Karte braucht "+size(total)+".");
        } finally { room.close(); }
        FileConnection part=null;
        OutputStream out=null;
        int saved=0;
        long check=System.currentTimeMillis();
        try {
            for(int i=0;i<count;i++) {
                int offset=0;
                while(need[i]) {
                    if(ui.cancelled) return;
                    if(System.currentTimeMillis()-check>15000) {
                        if(!wifi.still()) throw new IOException("WLAN verloren. Beim nächsten Laden geht es hier weiter.");
                        check=System.currentTimeMillis();
                    }
                    long start=System.currentTimeMillis();
                    byte[] data=link.fetch("map next "+a.id+" "+version+" "+i+" "+offset);
                    if(data.length<14 || data[0]!='M' || data[1]!='A' || data[2]!='P') throw new IOException(refusal(data));
                    for(int at=3;at<data.length;) {
                        int n=(data[at]&255)<<8|data[at+1]&255,from=number(data,at+2),length=data[at+6]<<8&0xff00|data[at+7]&255;
                        at+=8;
                        if(n>=count || length==0 || at+length>data.length) throw new IOException("Antwort nicht lesbar.");
                        byte[] e=entries[n];
                        if(need[n]) {
                            if(from!=(n==i?offset:0) || from+length>number(e,9)) throw new IOException("Antwort nicht lesbar.");
                            if(part==null) {
                                part=PodcastFiles.open(a.url+"block.part");
                                if(part.exists()) part.delete();
                                part.create();
                                out=part.openOutputStream();
                            }
                            out.write(data,at,length);
                            done+=length;
                            if(n==i) offset+=length;
                            if(from+length==number(e,9)) {
                                out.close();
                                out=null;
                                delete(a.url+file(e));
                                part.rename(file(e));
                                part.close();
                                part=null;
                                a.have.put(key(e),e);
                                need[n]=false;
                                if(++saved%20==0) save(a);
                            }
                        }
                        at+=length;
                    }
                    ui.progress((int)(100L*done/Math.max(1,total)),a.name+"\n"+size(done)+" von "+size(total));
                    long wait=100-(System.currentTimeMillis()-start);
                    if(wait>0) Thread.sleep(wait);
                }
            }
            // Blocks outside the current area.
            Hashtable current=new Hashtable();
            for(int i=0;i<count;i++) current.put(key(entries[i]),"");
            Vector gone=new Vector();
            for(Enumeration e=a.have.elements();e.hasMoreElements();) {
                byte[] b=(byte[])e.nextElement();
                if(!current.containsKey(key(b))) gone.addElement(b);
            }
            for(int i=0;i<gone.size();i++) {
                byte[] b=(byte[])gone.elementAt(i);
                delete(a.url+file(b));
                a.have.remove(key(b));
            }
            a.version=version;
            if("ready".equals(a.serverState)) a.serverVersion=version;
        } finally {
            try {
                if(out!=null) out.close();
                if(part!=null) { try { part.delete(); } finally { part.close(); } }
            } catch(Exception ignored) {}
            a.count();
            save(a);
        }
    }

    private static boolean same(byte[] a,byte[] b) {
        for(int i=0;i<ENTRY;i++) if(a[i]!=b[i]) return false;
        return true;
    }

    private static void skip(InputStream in,long n) throws IOException {
        while(n>0) {
            long now=in.skip(n);
            if(now<=0) {
                if(in.read()<0) throw new EOFException();
                now=1;
            }
            n-=now;
        }
    }

    /** One tile, or null outside the map. */
    static Image tile(Area a,int zoom,int x,int y) throws Exception {
        if(zoom<10 || zoom>16 || x<0 || y<0 || !a.have.containsKey(key(zoom,x/BLOCK,y/BLOCK))) return null;
        FileConnection f=(FileConnection)Connector.open(a.url+file(zoom,x/BLOCK,y/BLOCK),Connector.READ);
        try {
            InputStream raw=f.openInputStream();
            try {
                byte[] head=new byte[HEAD];
                DataInputStream in=new DataInputStream(raw);
                in.readFully(head);
                int index=y%BLOCK*BLOCK+x%BLOCK,before=0,length=number(head,4*index);
                for(int i=0;i<index;i++) before+=number(head,4*i);
                if(length<=0 || length>300000) return null;
                skip(raw,before);
                byte[] png=new byte[length];
                in.readFully(png);
                return Image.createImage(png,0,length);
            } finally { raw.close(); }
        } finally { f.close(); }
    }

    // ---- search

    /** Lower case, so that Strasse finds Straße. */
    static String fold(String s) {
        StringBuffer out=new StringBuffer();
        s=s.toLowerCase();
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c=='ß') out.append("ss");
            else if(c=='-') out.append(' ');
            else if(c!='.') out.append(c);
        }
        return out.toString();
    }

    /** Lines "name, x, y" that contain the text. Names that begin with it come first. */
    static Vector search(Area a,String text,int limit,Maps ui) throws Exception {
        Vector starts=new Vector(),others=new Vector();
        String wish=fold(text.trim());
        FileConnection f=(FileConnection)Connector.open(a.url+file(0,0,0),Connector.READ);
        try {
            InputStream in=f.openInputStream();
            try {
                byte[] block=new byte[8192],line=new byte[400];
                int length=0,n;
                while((n=in.read(block))>0 && !ui.cancelled && starts.size()<limit) {
                    for(int i=0;i<n;i++) {
                        if(block[i]!='\n') { if(length<line.length) line[length++]=block[i]; continue; }
                        String s=new String(line,0,length,"UTF-8");
                        length=0;
                        int tab=s.indexOf('\t');
                        if(tab<=0) continue;
                        int at=fold(s.substring(0,tab)).indexOf(wish);
                        if(at==0 && starts.size()<limit) starts.addElement(PhonePlanner.split(s,'\t'));
                        else if(at>0 && others.size()<limit) others.addElement(PhonePlanner.split(s,'\t'));
                    }
                }
            } finally { in.close(); }
        } finally { f.close(); }
        for(int i=0;i<others.size() && starts.size()<limit;i++) starts.addElement(others.elementAt(i));
        return starts;
    }
}
