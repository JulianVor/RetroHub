import java.io.*;
import java.util.Vector;
import javax.microedition.io.*;
import javax.microedition.lcdui.*;
import javax.microedition.rms.RecordStore;

/** Sends new camera photos to the server. Started by hand, and only while the router at home answers. */
final class PhotoSync implements Camera.Owner,Runnable,CommandListener {
    static final int CHUNK=16384, BATCH=400;
    private static final String[] USUAL={"192.168.178.1","192.168.2.1","192.168.0.1","192.168.1.1"};
    private final Display display;
    private final Displayable home,from;
    private final DeviceLink link;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command start=new Command("Hochladen",Command.OK,1);
    private final Command again=new Command("Neu prüfen",Command.SCREEN,2);
    private final Command router=new Command("Router-Adresse",Command.SCREEN,3);
    private final Command keep=new Command("Speichern",Command.OK,1);
    private StringItem state;
    private Form form;
    private Gauge bar;
    private TextBox edit;
    private volatile boolean stop;
    private boolean ready;
    private String gateway="";
    private String wifi;
    private boolean askOwn=true;
    private int slice=CHUNK;
    private String details="";
    private Camera camera;
    private Vector fresh;
    private final Command erase=new Command("Löschen",Command.OK,1);
    private final Command retain=new Command("Behalten",Command.BACK,1);
    /** URL and line of photos sent since opening. They may be offered for deletion. */
    private final Vector sent=new Vector();
    private Vector safe;
    private boolean erasing;
    /** Only deletes photos Google already has. Needs hardly any data, so any connection will do. */
    private boolean release;
    /** A photo has changed behind our back. The next search opens all of them. */
    private static boolean deep;

    /** Goes back to "from". Only the start screen shows the state. */
    PhotoSync(Display display,Displayable home,Displayable from,DeviceLink link) {
        this.display=display;
        this.from=from;
        this.home=home;
        this.link=link;
        try { gateway=saved(null); } catch(Exception ignored) {}
    }

    public boolean stopped() { return stop; }

    void begin() {
        stop=false;
        ready=false;
        screen("Suche dein WLAN …",false);
        new Thread(this).start();
    }

    void release() {
        release=true;
        stop=false;
        screen("Suche Fotos …",false);
        new Thread(this).start();
    }

    private void screen(String text,boolean gauge) {
        form=new Form(release?"Speicher freigeben":"Fotos");
        state=new StringItem(null,text);
        form.append(state);
        bar=null;
        if(gauge) form.append(bar=new Gauge(null,false,100,0));
        form.addCommand(back);
        form.setCommandListener(this);
        display.setCurrent(form);
    }

    /** Percent, or -1 without a bar. */
    public void progress(final String text,final int percent) {
        display.callSerially(new Runnable() {
            public void run() {
                if(stop) return;
                state.setText(text);
                if(bar!=null && percent>=0) bar.setValue(percent);
            }
        });
    }

    private void state(String note) {
        if(!release && home instanceof HomeScreen && ((HomeScreen)home).preview!=0) ((HomeScreen)home).update(6,note,note);
    }

    private void finish(final String text,final boolean offer) {
        display.callSerially(new Runnable() {
            public void run() {
                if(stop) return;
                state(offer?fresh.size()+" neu":text.startsWith("Fertig.") || text.startsWith("Alles aktuell")?"Abgeglichen":null);
                screen(text,false);
                ready=offer;
                form.addCommand(offer?start:again);
                if(!release) form.addCommand(router);
            }
        });
    }

    public void commandAction(Command c,Displayable d) {
        if(d==edit) {
            if(c==keep) {
                String value=edit.getString().trim();
                if(value.length()>0 && !local(value)) { edit.setTitle("Beginnt mit 192.168, 10 oder 172"); return; }
                gateway=value;
                try { saved(value); } catch(Exception ignored) {}
                begin();
            } else display.setCurrent(form);
            return;
        }
        if(c==retain) { safe=null; sent.removeAllElements(); }
        if(c==back || c==retain) { stop=true; display.setCurrent(from); }
        else if(c==erase && safe!=null) {
            erasing=true;
            screen("Lösche …",true);
            new Thread(this).start();
        }
        else if(c==again) { if(release) release(); else begin(); }
        else if(c==router) {
            edit=new TextBox("Router-Adresse",gateway,15,TextField.ANY);
            edit.addCommand(keep);
            edit.addCommand(back);
            edit.setCommandListener(this);
            display.setCurrent(edit);
        } else if(c==start && ready) {
            screen("Starte …",true);
            new Thread(this).start();
        }
    }

    private static String saved(String value) throws Exception {
        RecordStore db=RecordStore.openRecordStore("rh-router",true);
        try {
            if(value!=null) {
                byte[] b=value.getBytes("UTF-8");
                if(db.getNumRecords()==0) db.addRecord(b,0,b.length);
                else db.setRecord(1,b,0,b.length);
                return value;
            }
            byte[] b=db.getNumRecords()>0?db.getRecord(1):null;
            return b==null?"":new String(b,"UTF-8");
        } finally { db.closeRecordStore(); }
    }

    /** Private IPv4 addresses cannot be reached through the mobile network. */
    static boolean local(String address) {
        String[] part=PhonePlanner.split(address,'.');
        if(part.length!=4) return false;
        int[] n=new int[4];
        try {
            for(int i=0;i<4;i++) {
                n[i]=Integer.parseInt(part[i]);
                if(n[i]<0 || n[i]>255 || part[i].length()>3) return false;
            }
        } catch(NumberFormatException bad) { return false; }
        return n[0]==10 || n[0]==192 && n[1]==168 || n[0]==172 && n[1]>=16 && n[1]<32;
    }

    /** Any normal page of the router proves the home network. A proxy of the operator would answer with 5xx. */
    private boolean answers(String address) {
        HttpConnection c=null;
        String note;
        try {
            c=(HttpConnection)Connector.open("http://"+address+"/",Connector.READ,true);
            int code=c.getResponseCode();
            if(code>=200 && code<500 && code!=403 && code!=407) return true;
            note="Antwort "+code;
        } catch(Exception no) { note=reason(no); }
        finally { if(c!=null) try { c.close(); } catch(IOException ignored) {} }
        note(address+": "+note);
        return false;
    }

    private static String reason(Throwable ex) {
        String name=ex.getClass().getName(), text=ex.getMessage();
        name=name.substring(name.lastIndexOf('.')+1);
        return text==null || text.length()==0?name:name+" "+text.substring(0,Math.min(40,text.length()));
    }

    private synchronized void note(String text) { details+="\n"+text; }

    /** The phone's own address in the current network, or null. Opens a port for a moment without accepting anything. */
    private String own(boolean explain) {
        if(!askOwn) return null;
        String[] ways={"socket://:47123","socket://","datagram://:47124"};
        for(int way=0;way<ways.length;way++) {
            Connection c=null;
            try {
                c=Connector.open(ways[way]);
                String at=way<2?((ServerSocketConnection)c).getLocalAddress():((UDPDatagramConnection)c).getLocalAddress();
                if(explain) note("Eigene Adresse: "+at);
                if(at!=null && local(at)) return at;
            } catch(Throwable no) { if(explain) note("Eigene Adresse: "+reason(no)); }
            finally { if(c!=null) try { c.close(); } catch(IOException ignored) {} }
        }
        return null;
    }

    /** Mobile networks hand out other ranges, so this one means a router nearby. */
    private static boolean home(String address) { return address!=null && address.startsWith("192.168."); }

    /** The own address decides, or else a router that answers. */
    boolean connected() {
        details="";
        String own=own(true);
        if(home(own)) { wifi=null; return true; }
        Vector all=new Vector();
        if(gateway.length()>0) all.addElement(gateway);
        if(own!=null) {
            String net=own.substring(0,own.lastIndexOf('.')+1);
            all.addElement(net+"1");
            all.addElement(net+"254");
        }
        if(gateway.length()==0 || own!=null) for(int i=0;i<USUAL.length;i++) all.addElement(USUAL[i]);
        String[] candidates=new String[all.size()];
        all.copyInto(candidates);
        return wifi(candidates);
    }

    /** Asks all candidates at once, because a missing address may take long to fail. */
    private boolean wifi(final String[] candidates) {
        final String[] found={null};
        final int[] open={candidates.length};
        for(int i=0;i<candidates.length;i++) {
            final String address=candidates[i];
            new Thread(new Runnable() {
                public void run() {
                    boolean yes=answers(address);
                    synchronized(found) {
                        if(yes && found[0]==null) found[0]=address;
                        open[0]--;
                        found.notifyAll();
                    }
                }
            }).start();
        }
        long end=System.currentTimeMillis()+25000;
        synchronized(found) {
            while(found[0]==null && open[0]>0 && !stop) {
                long left=end-System.currentTimeMillis();
                if(left<=0) break;
                try { found.wait(Math.min(left,500)); } catch(InterruptedException ex) { break; }
            }
            if(found[0]!=null) wifi=found[0];
            return found[0]!=null;
        }
    }

    boolean still() { return wifi==null?home(own(false)):wifi(new String[]{wifi}); }

    public void run() {
        try {
            if(erasing) { erasing=false; erase(); }
            else if(ready) { ready=false; upload(); }
            else if(release) uploaded();
            else check();
        } catch(SecurityException ex) {
            finish("Zugriff auf die Fotos wurde nicht erlaubt. In den Berechtigungen der App das Lesen und Schreiben von Benutzerdaten erlauben.",false);
        } catch(OutOfMemoryError ex) { finish("Zu wenig Speicher. App neu starten.",false); }
        catch(Problem ex) { finish(ex.getMessage(),false); }
        catch(Throwable ex) { finish("Abgebrochen ("+ex.getClass().getName()+"). Schon übertragene Fotos bleiben gespeichert.",false); }
    }

    private static final class Problem extends Exception {
        Problem(String text) { super(text); }
    }

    /** All photos on the phone. The server then says which of them Google has. */
    private void uploaded() throws Exception {
        ask(new byte[0],"photos");
        if(!Camera.possible()) throw new Problem("Dieses Gerät gibt Apps keine Dateien frei.");
        camera=new Camera(this);
        camera.find(!deep);
        deep=false;
        sent.removeAllElements();
        for(int i=0;i<camera.lines.size();i++) sent.addElement(new String[]{(String)camera.urls.elementAt(i),(String)camera.lines.elementAt(i)});
        if(sent.size()==0) finish("Keine Kamerafotos auf dem Handy.",false);
        else if(!stop) offer(null);
    }

    private void check() throws Exception {
        if(!connected()) {
            if(!stop) throw new Problem("Kein WLAN erkannt. Fotos gehen nur über dein WLAN, damit kein Datenvolumen verbraucht wird.\n\n"
                +"Bist du verbunden, trage in den Optionen unter Router-Adresse die Adresse deines Routers ein.\n\nPrüfung:"+details
                +(details.indexOf("192.168.")<0?"\nRouter: keine Antwort":""));
            return;
        }
        String hello=ask(new byte[0],"photos");
        if(System.getProperty("microedition.io.file.FileConnection.version")==null) throw new Problem("Dieses Gerät gibt Apps keine Dateien frei.");
        progress("Suche Fotos …",-1);
        camera=new Camera(this);
        camera.find(!deep);
        deep=false;
        int all=camera.lines.size();
        if(all==0) throw new Problem("Keine Kamerafotos gefunden."+(camera.places.length()==0?" Kein Ordner DCIM vorhanden.":" Durchsucht:"+camera.places));
        fresh=new Vector();
        long bytes=0;
        for(int from=0;from<all && !stop;from+=BATCH) {
            progress("Vergleiche mit Google …",-1);
            StringBuffer list=new StringBuffer("L");
            int to=Math.min(all,from+BATCH);
            for(int i=from;i<to;i++) { if(i>from) list.append('\n'); list.append(camera.lines.elementAt(i)); }
            String known=ask(list.toString().getBytes("UTF-8"),null);
            if(!known.startsWith("L\t") || known.length()!=2+to-from) throw new Problem("Server aktualisieren.");
            for(int i=from;i<to;i++) if(known.charAt(2+i-from)=='0') {
                fresh.addElement(new Integer(i));
                bytes+=size(i);
            }
        }
        if(fresh.size()==0) offer("Alles aktuell. "+all+" Fotos sind schon hochgeladen.");
        else finish(fresh.size()+(fresh.size()==1?" neues Foto":" neue Fotos")+" von "+all+", zusammen "+amount(bytes)
            +".\n\nBeim Hochladen die App geöffnet lassen. Zurück bricht ab, der Rest folgt beim nächsten Mal.",true);
    }

    private static String amount(long bytes) {
        long tenth=bytes*10/1048576;
        return tenth/10+","+tenth%10+" MB";
    }

    private long size(int i) {
        return Long.parseLong(PhonePlanner.split((String)camera.lines.elementAt(i),'\t')[1]);
    }

    /** Sends a text command or a binary part, three attempts. Every part may arrive twice. */
    private String ask(byte[] part,String command) throws Exception {
        for(int n=1;;n++) {
            String reply;
            try { reply=command!=null?link.send(command):link.bulk(part); }
            catch(Exception ex) {
                if(n==3 || stop) throw new Problem("Verbindung zum Server unterbrochen ("+reason(ex)+"). Schon übertragene Fotos bleiben gespeichert.");
                if(part!=null && part.length>1029 && part[0]=='D') throw new IOException(reason(ex));
                Thread.sleep(n*2000);
                continue;
            }
            if(reply.startsWith("E\t")) throw new Problem(reply.substring(2));
            return reply;
        }
    }

    private void upload() throws Exception {
        Gallery.outdated();
        try { transfer(); } finally { Gallery.outdated(); }
    }

    private void transfer() throws Exception {
        int total=fresh.size(), done=0, known=0;
        for(int n=0;n<total && !stop;n++) {
            int i=((Integer)fresh.elementAt(n)).intValue();
            String before=(String)camera.lines.elementAt(i), line=camera.current(i);
            if(!line.equals(before)) deep=true;
            String title="Foto "+(n+1)+" von "+total;
            if(size(i)>15000000L) { known++; continue; }
            String result=photo((String)camera.urls.elementAt(i),line,size(i),title);
            if(result==null) return;
            if(result.equals("KNOWN")) known++; else done++;
            sent.addElement(new String[]{(String)camera.urls.elementAt(i),line});
        }
        if(!stop) offer("Fertig. "+done+(done==1?" Foto":" Fotos")+" hochgeladen."
            +(known>0?" "+known+" übersprungen, weil schon vorhanden oder über 15 MB.":"")+"\n\nIn Google Fotos im Album Sony Ericsson W995.");
    }

    /** Asks about deleting, but only for photos that Google confirms at this moment. */
    private void offer(String text) throws Exception {
        final Vector there=new Vector();
        String trouble=null;
        if(sent.size()>0) progress("Prüfe die Fotos bei Google …",100);
        for(int from=0;from<sent.size() && trouble==null && !stop;from+=50) {
            StringBuffer list=new StringBuffer("V");
            int to=Math.min(sent.size(),from+50);
            for(int i=from;i<to;i++) { if(i>from) list.append('\n'); list.append(((String[])sent.elementAt(i))[1]); }
            try {
                String mask=ask(list.toString().getBytes("UTF-8"),null);
                if(!mask.startsWith("V\t") || mask.length()!=2+to-from) throw new Problem("Server aktualisieren.");
                for(int i=from;i<to;i++) if(mask.charAt(2+i-from)=='1') there.addElement(sent.elementAt(i));
            } catch(Problem no) { trouble=no.getMessage(); }
        }
        if(release) {
            if(trouble!=null) throw new Problem("Löschen ist gerade nicht möglich: "+trouble);
            long bytes=0;
            for(int i=0;i<there.size();i++) bytes+=Long.parseLong(PhonePlanner.split(((String[])there.elementAt(i))[1],'\t')[1]);
            int others=sent.size()-there.size();
            text=there.size()==0?"Nichts zu löschen. Keines der "+sent.size()+" Fotos auf dem Handy liegt nachweislich bei Google. Bitte erst hochladen."
                :"Das macht "+amount(bytes)+" frei."+(others>0?" "+others+(others==1?" weiteres Foto bleibt":" weitere Fotos bleiben")+" auf dem Handy, weil der Upload nicht nachweisbar ist.":"");
        } else if(trouble!=null) text+="\n\nLöschen vom Handy ist gerade nicht möglich: "+trouble;
        if(there.size()==0) { finish(text,false); return; }
        final String question=text+"\n\n"+there.size()+(there.size()==1?" Foto liegt":" Fotos liegen")+" nachweislich bei Google. Jetzt endgültig vom Handy löschen?";
        display.callSerially(new Runnable() {
            public void run() {
                if(stop) return;
                state("Abgeglichen");
                screen(question,false);
                form.setTitle("Vom Handy löschen?");
                form.removeCommand(back);
                form.addCommand(retain);
                form.addCommand(erase);
                safe=there;
            }
        });
    }

    private void erase() {
        Vector all=safe;
        safe=null;
        int gone=0, left=0;
        for(int i=0;i<all.size() && !stop;i++) {
            String[] photo=(String[])all.elementAt(i);
            progress("Lösche Foto "+(i+1)+" von "+all.size(),(i+1)*100/all.size());
            try { if(Camera.delete(photo[0],photo[1])) gone++; else left++; }
            catch(IOException no) { left++; }
            sent.removeElement(photo);
        }
        if(left>0) deep=true;
        finish(gone+(gone==1?" Foto":" Fotos")+" vom Handy gelöscht. In Google Fotos bleiben sie erhalten."
            +(left>0?"\n\n"+left+" nicht gelöscht, weil verändert oder nicht löschbar.":""),false);
    }

    private String photo(String url,String line,long size,String title) throws Exception {
        progress(title,0);
        ask(("S"+line).getBytes("UTF-8"),null);
        InputStream in=null;
        try {
            in=camera.read(url);
            byte[] block=new byte[CHUNK+5];
            for(int at=0,checked=-200000;at<size;) {
                if(stop) return null;
                if(at-checked>=200000) {
                    checked=at;
                    if(!still()) {
                        if(!stop) throw new Problem("WLAN verloren. Schon übertragene Fotos bleiben gespeichert.");
                        return null;
                    }
                }
                int want=(int)Math.min(CHUNK,size-at), have=0;
                while(have<want) {
                    int got=in.read(block,5+have,want-have);
                    if(got<0) throw new Problem("Foto nicht lesbar: "+url.substring(8));
                    have+=got;
                }
                for(int done=0;done<want;) {
                    if(stop) return null;
                    int now=Math.min(slice,want-done);
                    byte[] part=new byte[now+5];
                    part[0]='D';
                    for(int b=0;b<4;b++) part[1+b]=(byte)(at>>>(24-8*b));
                    System.arraycopy(block,5+done,part,5,now);
                    try { ask(part,null); }
                    catch(IOException big) {
                        // Some networks and phones only pass small packets. Sizes stay divisible, so repeats fit.
                        slice=Math.max(1024,slice/4);
                        continue;
                    }
                    done+=now;
                    at+=now;
                    progress(title+"\n"+amount(at)+" von "+amount(size),(int)(at*100L/size));
                }
            }
        } finally {
            if(in!=null) try { in.close(); } catch(IOException ignored) {}
            camera.close();
        }
        String result=ask(new byte[]{'E'},null);
        progress(title+"\nGoogle speichert …",100);
        for(int n=0;result.equals("WAIT");n++) {
            if(stop) return null;
            if(n==90) throw new Problem("Google Fotos antwortet nicht. Bitte später fortsetzen.");
            Thread.sleep(n<3?700:2000);
            result=ask(null,"photo");
        }
        return result;
    }
}
