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
        /** Hiking style: of the tiles on the card, and of the map on the server. */
        boolean hike,serverHike;
        String id,name,version="",url="";
        int x,y,radius,micro,max;
        int viewX,viewY,viewZoom;
        /** Block key to its 13 byte index entry. */
        final Hashtable have=new Hashtable();
        int record,bytes;
        // Only known after asking the server.
        String serverState,serverVersion="";
        int serverBytes;

        boolean usable() { return max>0; }
        boolean shops() { return have.containsKey(key(0,1,0)); }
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
        return new Integer(zoom==0?NAMES|x:zoom-10<<28|x<<14|y);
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
        settings(false);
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
                    a.hike=in.available()>0 && in.readBoolean();  // Missing before 0.16.0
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
        out.writeBoolean(a.hike);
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
            a.serverHike=f.length>5 && f[5].equals("W");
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
        try { delete(a.url+"block.part"); delete(a.url); } catch(IOException notEmpty) {}
        a.url="";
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

    /** Pauses in seconds before the next attempt. A map needs hundreds of requests, so single failures are normal. */
    static int[] pauses={1,2,4,8,15,20};

    private static String reason(Throwable ex) {
        String name=ex.getClass().getName(),text=ex.getMessage();
        name=name.substring(name.lastIndexOf('.')+1);
        return text==null || text.length()==0?name:name+": "+text;
    }

    private static byte[] request(DeviceLink link,String command,Maps ui) throws Exception {
        for(int n=0;;n++) {
            try { return link.fetch(command); }
            catch(SecurityException denied) { throw denied; }
            catch(Exception ex) {
                if(ui.cancelled) return null;
                if(n==pauses.length) throw new IOException("Verbindung zum Server unterbrochen ("+reason(ex)+"). Erneut laden setzt hier fort.");
                ui.note("Verbindung unterbrochen, Versuch "+(n+2)+" von "+(pauses.length+1)+" …");
                for(int s=0;s<pauses[n]*5 && !ui.cancelled;s++) Thread.sleep(200);
                if(ui.cancelled) return null;
            }
        }
    }

    /** Fetches only blocks that are new or changed. An interrupted download continues later. */
    /** The folder may be gone: map deleted here, card emptied or exchanged. Then nothing of the map is left either. */
    private static void prepare(Area a) throws IOException {
        if(a.url.length()>0) {
            boolean there=false;
            for(int n=0;n<3;n++) try {
                FileConnection f=PodcastFiles.open(a.url);
                try { there=f.exists(); } finally { f.close(); }
                break;
            } catch(IOException busy) { try { Thread.sleep(300); } catch(InterruptedException ignored) {} }
            if(there) {
                // Left behind by versions before 0.15.1.
                try { delete(a.url+"block.part"); } catch(IOException unimportant) {}
                return;
            }
        }
        a.have.clear();
        a.version="";
        try {
            String dir=PodcastFiles.directory()+"maps/";
            PodcastFiles.folder(dir);
            dir+=a.id+"/";
            PodcastFiles.folder(dir);
            a.url=dir;
        } catch(IOException ex) { throw new IOException("Speicherkarte: Der Kartenordner lässt sich nicht anlegen ("+reason(ex)+")."); }
    }

    void download(Area a,DeviceLink link,PhotoSync wifi,Maps ui) throws Exception {
        if(!wifi.connected()) throw new IOException("Kein WLAN erkannt. Karten werden nur im WLAN geladen.");
        byte[] raw=request(link,"map list "+a.id,ui);
        if(raw==null) return;
        if(raw.length<29 || raw[0]!='K' || raw[1]!='A' || raw[2]!='R') throw new IOException(refusal(raw));
        String version=new String(raw,3,8,"UTF-8");
        DataInputStream head=new DataInputStream(new ByteArrayInputStream(raw,11,raw.length-11));
        a.x=head.readInt(); a.y=head.readInt(); a.radius=head.readUnsignedShort(); a.micro=head.readInt();
        a.name=head.readUTF();
        a.hike=a.serverHike;
        prepare(a);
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
        FileConnection room=PodcastFiles.open(a.url);
        try {
            long free=room.availableSize();
            if(free>=0 && free<total+2000000L) throw new IOException("Zu wenig Platz. Die Karte braucht "+size(total)+".");
        } finally { room.close(); }
        FileConnection part=null;
        OutputStream out=null;
        int saved=0,trouble=0;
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
                    byte[] data=request(link,"map next "+a.id+" "+version+" "+i+" "+offset,ui);
                    if(data==null) return;
                    if(data.length<14 || data[0]!='M' || data[1]!='A' || data[2]!='P') throw new IOException(refusal(data));
                    for(int at=3;at<data.length;) {
                        int n=(data[at]&255)<<8|data[at+1]&255,from=number(data,at+2),length=data[at+6]<<8&0xff00|data[at+7]&255;
                        at+=8;
                        if(n>=count || length==0 || at+length>data.length) throw new IOException("Antwort nicht lesbar.");
                        byte[] e=entries[n];
                        if(need[n]) {
                            if(from!=(n==i?offset:0) || from+length>number(e,9)) throw new IOException("Antwort nicht lesbar.");
                            boolean complete=from+length==number(e,9);
                            String step="Öffnen";
                            try {
                                if(part==null) {
                                    // Straight to its place. Until it is complete the block does not count as loaded.
                                    a.have.remove(key(e));
                                    part=PodcastFiles.open(a.url+file(e));
                                    step="Ersetzen";
                                    if(part.exists()) part.delete();
                                    step="Anlegen";
                                    part.create();
                                    step="Beschreiben";
                                    out=part.openOutputStream();
                                }
                                step="Schreiben";
                                out.write(data,at,length);
                                if(complete) {
                                    out.close();
                                    out=null;
                                    part.close();
                                    part=null;
                                }
                            } catch(IOException ex) {
                                // Start this block again. Its file may have been in use for a moment.
                                discard(part,out);
                                part=null;
                                out=null;
                                if(trouble==2) try { PodcastFiles.folder(a.url); } catch(IOException reported) {}
                                if(++trouble>5) throw new IOException("Speicherkarte: "+step+" von "+file(e)+" nicht möglich ("+reason(ex)+"). Karte und freien Platz prüfen.");
                                done-=from;
                                offset=0;
                                Thread.sleep(500*trouble);
                                break;
                            }
                            done+=length;
                            if(n==i) offset+=length;
                            if(complete) {
                                trouble=0;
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
            discard(part,out);
            a.count();
            save(a);
        }
    }

    private static void discard(FileConnection part,OutputStream out) {
        try { if(out!=null) out.close(); } catch(Exception ignored) {}
        if(part==null) return;
        try { part.delete(); } catch(Exception ignored) {}
        try { part.close(); } catch(Exception ignored) {}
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

    /** Lower case and without marks, so that most lines can be refused without making a String. */
    private static boolean contains(byte[] line,int length,byte[] wish) {
        for(int i=0;i<length;i++) {
            int n=0;
            for(int k=i;k<length && n<wish.length;k++) {
                int c=line[k];
                if(c=='.') continue;
                if(c>='A' && c<='Z') c+=32;
                if(c!=wish[n]) break;
                n++;
            }
            if(n==wish.length) return true;
        }
        return false;
    }

    /** The longest run of plain letters. Runs end at s, because ss may stand for one sharp s. */
    static byte[] plain(String wish) {
        int from=0,best=0,length=0;
        for(int i=0;i<=wish.length();i++) {
            char c=i<wish.length()?wish.charAt(i):' ';
            if((c>='a' && c<='z' && c!='s') || c>='0' && c<='9') continue;
            if(i-from>length) { best=from; length=i-from; }
            from=i+1;
        }
        byte[] out=new byte[length];
        for(int i=0;i<length;i++) out[i]=(byte)wish.charAt(best+i);
        return out;
    }

    // ---- tiles and places from the network

    /** The map without an area. Its tiles come one by one and stay on the card. */
    final Area live=new Area();
    /** Fill the gaps of offline maps as well. */
    boolean online;
    private static final int MOST=60000000;
    private static final long OLD=60L*86400000;
    private String cache="";
    int cached;
    private boolean broken;
    private final Hashtable folders=new Hashtable();

    private void settings(boolean write) throws Exception {
        live.id="online"; live.name="Online-Karte"; live.version="-"; live.max=16;
        RecordStore db=RecordStore.openRecordStore("rh-maplive",true);
        try {
            if(!write) {
                if(db.getNumRecords()==0) return;
                DataInputStream in=new DataInputStream(new ByteArrayInputStream(db.getRecord(1)));
                online=in.readBoolean(); cache=in.readUTF(); cached=in.readInt();
                live.viewX=in.readInt(); live.viewY=in.readInt(); live.viewZoom=in.readInt();
                live.hike=in.available()>0 && in.readBoolean();
                return;
            }
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(buf);
            out.writeBoolean(online); out.writeUTF(cache); out.writeInt(cached);
            out.writeInt(live.viewX); out.writeInt(live.viewY); out.writeInt(live.viewZoom);
            out.writeBoolean(live.hike);
            byte[] data=buf.toByteArray();
            if(db.getNumRecords()==0) db.addRecord(data,0,data.length); else db.setRecord(1,data,0,data.length);
        } finally { db.closeRecordStore(); }
    }

    synchronized void remember() { try { settings(true); } catch(Exception optional) {} }

    boolean caching() { return cache.length()>0; }

    private String place(boolean hike,int zoom,int x,int y) { return cache+(hike?"w":"")+zoom+"-"+(x>>4)+"-"+(y>>4)+"/"; }

    /** A tile kept from an earlier look, or null. Old ones are fetched again when there is a network. */
    Image kept(boolean hike,int zoom,int x,int y,boolean network) {
        if(cache.length()==0) return null;
        try {
            FileConnection f=(FileConnection)Connector.open(place(hike,zoom,x,y)+x+"-"+y+".rhm",Connector.READ);
            try {
                if(!f.exists() || network && System.currentTimeMillis()-f.lastModified()>OLD) return null;
                byte[] png=new byte[(int)f.fileSize()];
                DataInputStream in=f.openDataInputStream();
                try { in.readFully(png); } finally { in.close(); }
                return Image.createImage(png,0,png.length);
            } finally { f.close(); }
        } catch(Exception unreadable) { return null; }
    }

    /** Keeping is optional: without room or permission the map still works. */
    synchronized void keep(boolean hike,int zoom,int x,int y,byte[] data,int at,int length) {
        if(broken || cached>MOST) return;
        try {
            // Once per start, because the card may have been emptied or exchanged.
            if(folders.size()==0) {
                String dir=PodcastFiles.directory()+"maps/";
                PodcastFiles.folder(dir);
                dir+="online/";
                PodcastFiles.folder(dir);
                if(!dir.equals(cache)) { cache=dir; remember(); }
            }
            String dir=place(hike,zoom,x,y);
            if(!folders.containsKey(dir)) { PodcastFiles.folder(dir); folders.put(dir,""); }
            FileConnection f=PodcastFiles.open(dir+x+"-"+y+".rhm");
            try {
                if(f.exists()) f.delete();
                f.create();
                OutputStream out=f.openOutputStream();
                try { out.write(data,at,length); } finally { out.close(); }
            } finally { f.close(); }
            cached+=length;
        } catch(Exception full) { broken=true; }
    }

    synchronized void clear(Maps ui) throws Exception {
        if(cache.length()==0) return;
        Vector dirs=names(cache);
        for(int i=0;i<dirs.size();i++) {
            String dir=cache+dirs.elementAt(i);
            Vector files=names(dir);
            for(int k=0;k<files.size();k++) delete(dir+files.elementAt(k));
            delete(dir);
            ui.progress(100*(i+1)/dirs.size(),"Leere Zwischenspeicher");
        }
        folders.clear();
        cached=0;
        broken=false;
        remember();
    }

    private static Vector names(String url) throws IOException {
        Vector out=new Vector();
        FileConnection dir=(FileConnection)Connector.open(url,Connector.READ);
        try { if(dir.exists()) for(Enumeration e=dir.list();e.hasMoreElements();) out.addElement(e.nextElement()); }
        finally { dir.close(); }
        return out;
    }

    /** Asks until the server is done. Null after a cancel. */
    static byte[] patient(DeviceLink link,String command,Maps ui) throws Exception {
        for(int n=0;n<60;n++) {
            byte[] data=link.fetch(command);
            if(ui.cancelled) return null;
            if(data.length!=4 || data[0]!='W') return data;
            ui.note("Frage den Ladendienst … "+(n+1)*2+" s");
            for(int s=0;s<10 && !ui.cancelled;s++) Thread.sleep(waiting);
            if(ui.cancelled) return null;
        }
        throw new IOException("Der Ladendienst antwortet nicht. Bitte später erneut versuchen.");
    }

    static int waiting=200;

    static Vector remotePlaces(DeviceLink link,char group,String text,int x,int y,boolean open,String[] holidays,Maps ui) throws Exception {
        byte[] data=patient(link,"map shops "+(group==0?'0':group)+" "+x+" "+y+(group==0?" "+text.trim():""),ui);
        if(data==null) return new Vector();
        if(data.length<4 || data[0]!='H' || data[1]!='\t') throw new IOException(refusal(data));
        return read(new ByteArrayInputStream(data),group,"",x,y,open,50,holidays,ui);
    }

    static Vector remoteSearch(DeviceLink link,String text) throws Exception {
        String[] lines=PhonePlanner.split(link.send("map find "+text.trim()),'\n');
        if(!lines[0].equals("F")) throw new IOException("Suche nicht verfügbar.");
        Vector out=new Vector();
        for(int i=1;i<lines.length;i++) {
            String[] r=PhonePlanner.split(lines[i],'\t');
            if(r.length==3) out.addElement(r);
        }
        return out;
    }

    /** Nearest places of one category, or with a text in name or kind when the category is 0. */
    static Vector places(Area a,char group,String text,int x,int y,boolean open,int limit,String[] holidays,Maps ui) throws Exception {
        FileConnection f=(FileConnection)Connector.open(a.url+file(0,1,0),Connector.READ);
        try { return read(f.openInputStream(),group,text,x,y,open,limit,holidays,ui); }
        finally { f.close(); }
    }

    private static Vector read(InputStream in,char group,String text,int x,int y,boolean open,int limit,String[] holidays,Maps ui) throws Exception {
        Vector out=new Vector();
        Date now=new Date();
        String wish=fold(text.trim());
        byte[] quick=plain(wish);
            try {
                byte[] block=new byte[8192],line=new byte[1200];
                int length=0,n,left=Integer.MAX_VALUE;
                boolean head=true;
                while(left>0 && !ui.cancelled && (n=in.read(block))>0) {
                    long jump=0;
                    for(int i=0;i<n && left>0;i++) {
                        if(jump>0) { int now2=(int)Math.min(jump,n-i); jump-=now2; i+=now2-1; continue; }
                        left--;
                        if(block[i]!='\n') { if(length<line.length) line[length++]=block[i]; continue; }
                        int size=length;
                        length=0;
                        if(head) {
                            head=false;
                            String[] h=PhonePlanner.split(new String(line,0,size,"UTF-8"),'\t');
                            holidays[0]=h[1];
                            left=Integer.MAX_VALUE;
                            if(group==0) continue;
                            left=0;
                            String[] parts=PhonePlanner.split(h[2],' ');
                            for(int k=0;k<parts.length;k++) if(parts[k].length()>0 && parts[k].charAt(0)==group) {
                                int colon=parts[k].indexOf(':');
                                jump=Integer.parseInt(parts[k].substring(1,colon));
                                left=Integer.parseInt(parts[k].substring(colon+1));
                            }
                            continue;
                        }
                        if(quick.length>0 && !contains(line,size,quick)) continue;
                        // Coordinates first: far places are left out early.
                        int at=2,px=0,py=0;
                        while(at<size && line[at]!='\t') px=px*10+line[at++]-'0';
                        at++;
                        while(at<size && line[at]!='\t') py=py*10+line[at++]-'0';
                        double dx=px-x,dy=py-y,far=dx*dx+dy*dy;
                        if(out.size()>=limit && ((PlaceList.Place)out.lastElement()).distance<=far) continue;
                        String[] s=PhonePlanner.split(new String(line,0,size,"UTF-8"),'\t');
                        if(s.length<8) continue;
                        if(wish.length()>0 && fold(s[3]).indexOf(wish)<0 && fold(s[7]).indexOf(wish)<0) continue;
                        Hours hours=new Hours(s[4],now,holidays[0]);
                        if(open && hours.state<=0) continue;
                        PlaceList.Place p=new PlaceList.Place();
                        p.group=s[0].charAt(0); p.x=px; p.y=py; p.name=s[3]; p.hours=s[4]; p.address=s[5]; p.phone=s[6]; p.kind=s[7];
                        p.now=hours; p.distance=far;
                        int slot=out.size();
                        while(slot>0 && ((PlaceList.Place)out.elementAt(slot-1)).distance>far) slot--;
                        out.insertElementAt(p,slot);
                        if(out.size()>limit) out.removeElementAt(limit);
                    }
                    if(jump>0) skip(in,jump);
                }
            } finally { in.close(); }
        return out;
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
