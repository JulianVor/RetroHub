import java.io.*;
import java.util.Calendar;
import java.util.Date;
import java.util.Hashtable;
import java.util.Vector;
import javax.microedition.lcdui.*;
import javax.microedition.rms.RecordStore;

/**
 * All photos in one overview, each only once: those on the phone and those RetroHub has uploaded.
 * The server knows which belong together. The last overview is stored and shows at once. The server is only asked
 * again after changes on the phone, after uploading and once a day. It shrinks cloud photos to the screen, so mobile data is enough.
 */
final class Gallery extends Canvas implements CommandListener,Runnable,Camera.Owner {
    private static final int COLUMNS=3, ROWS=3, KEEP=300000;
    private static final int BACK=0x0d1528, SOFT=0xb6c4df, EMPTY=0x1b253e, MARK=0xff9838;
    private final Display display;
    private final Displayable home;
    private final DeviceLink link;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command look=new Command("Ansehen",Command.SCREEN,0);
    private final Command larger=new Command("Zoom",Command.SCREEN,0);
    private final Command options=new Command("Optionen",Command.OK,1);
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    int total=-1,index;
    boolean full,loading;
    String problem;
    /** Request whose picture is on the screen. */
    String shown="";
    private String token,failed="";
    private boolean closed,renew,again;
    private Image picture;
    private String[] days=new String[0];
    private int[][] sizes=new int[0][];
    /** Position on the server and in the camera search for each photo, -1 where it is missing. */
    int[] cloud=new int[0], local=new int[0];
    /** Why the server could not tell what is uploaded. Then only photos of the phone are listed, without marks. */
    String alone;
    private String place="",note;
    private Camera camera;
    /** Newest known state, maybe not on the screen yet. Only the loading thread puts it there. */
    private Listing latest,pending;
    /** Background check: running, has to ask the server, is asking it, result needed even in full screen. */
    private boolean refreshing,must,asking,urgent;
    /** Counts manual reloads. Older background results are dropped. */
    private int epoch;
    /** Decoded photo of the phone. */
    private Jpeg big;
    private int bigIndex=-1, decoding=-1;
    private boolean rough,visit,deep;
    /** Last request in advance, so that it is not repeated for ever. */
    private String tried="";
    private int turn,zoom=1,stepX,stepY,ahead=1;
    private long pressed;
    /** Encoded pictures by request, oldest first. */
    private final Hashtable cache=new Hashtable();
    private final Vector order=new Vector();
    private int cached;

    Gallery(Display display,Displayable home,DeviceLink link) {
        this.display=display; this.home=home; this.link=link;
        addCommand(back);
        addCommand(options);
        setCommandListener(this);
    }

    /** Left key: everything besides looking. */
    private void options() {
        final List list=new List("Fotos",Choice.IMPLICIT);
        list.append("Neue hochladen (WLAN)",null);
        list.append("Speicher freigeben",null);
        list.append("Neu laden",null);
        if(full) list.append("Drehen",null);
        final Command leave=new Command("Zurück",Command.BACK,1);
        final Gallery here=this;
        list.addCommand(leave);
        list.setCommandListener(new CommandListener() {
            public void commandAction(Command c,Displayable d) {
                if(c!=leave && c!=List.SELECT_COMMAND) return;
                int choice=c==leave?-1:list.getSelectedIndex();
                if(choice==0 || choice==1) {
                    visit=true;
                    PhotoSync sync=new PhotoSync(display,home,here,link);
                    if(choice==0) sync.begin(); else sync.release();
                    return;
                }
                display.setCurrent(here);
                if(choice==2) { if(full) full(false); deep=true; again(); }
                else if(choice==3) rotate();
            }
        });
        display.setCurrent(list);
    }

    /** Back from uploading or deleting: marks and photos may have changed. */
    protected void showNotify() {
        if(!visit) return;
        visit=false;
        if(full) full(false);
        refresh(false);
    }

    public boolean stopped() { return closed || decoding>=0 && (!full || decoding!=index); }

    public void progress(String text,int percent) { note=text.replace('\n',' '); repaint(); }

    void begin() {
        display.setCurrent(this);
        new Thread(this).start();
    }

    private int line() { return Math.max(normal.getHeight(),bold.getHeight()); }
    private int tile(int w,int h) { return Math.max(40,Math.min(160,Math.min(w/COLUMNS,(h-2*line()-10)/ROWS))); }
    private int offset(int i) { return i/(COLUMNS*ROWS)*(COLUMNS*ROWS); }

    private String sheet(int offset) { return "page "+token+" "+offset+" "+tile(getWidth(),getHeight()); }

    private String photo(int i,boolean plain) {
        int z=plain?1:zoom, x=0, y=0;
        if(z>1) {
            x=over(0)*stepX/Math.max(1,steps(0));
            y=over(1)*stepY/Math.max(1,steps(1));
        }
        return (cloud[i]>=0?"gallery view "+token+" "+cloud[i]:"photo "+token+" "+local[i])+" "+screen(0)+" "+screen(1)+" "+turn+" "+z+" "+x+" "+y;
    }

    private int screen(int axis) { return Math.max(100,Math.min(480,axis==0?getWidth():getHeight())); }

    /** Pixels of the enlarged photo outside the screen. */
    private int over(int axis) {
        int[] size=index<sizes.length?sizes[index]:null;
        long w=size==null || size[0]<1?4:size[turn], h=size==null || size[1]<1?3:size[1-turn];
        long sw=screen(0)*zoom, sh=screen(1)*zoom;
        // The photo touches the box on its tighter side.
        long part=axis==0?Math.min(sw,sh*w/h):Math.min(sh,sw*h/w);
        return (int)Math.max(0,part-screen(axis));
    }

    /** Moves of half a screen from one edge to the other. */
    private int steps(int axis) { return (over(axis)*2+screen(axis)-1)/screen(axis); }

    private String need() { return full?photo(index,false):sheet(offset(index)); }

    private String next() {
        if(full) {
            int i=index+ahead;
            return zoom>1 || i<0 || i>=total || cloud[i]<0?null:photo(i,true);
        }
        int at=offset(index)+COLUMNS*ROWS;
        return at<total?sheet(at):null;
    }

    public void run() {
        while(true) {
            String want;
            boolean early=false;
            synchronized(this) {
                while(true) {
                    if(closed) return;
                    if(renew) { renew=false; epoch++; pending=null; urgent=false; total=-1; failed=""; cache.clear(); order.removeAllElements(); cached=0; picture=null; shown=""; big=null; bigIndex=-1; tried=""; want=null; break; }
                    if(total<0 && problem==null) { want=null; break; }
                    if(pending!=null && (!full || urgent)) { adopt(pending); pending=null; urgent=false; }
                    if(total>0) {
                        want=need();
                        if(!want.equals(shown) && !want.equals(failed)) break;
                        if(want.equals(shown)) {
                            want=next();
                            if(want!=null && !cache.containsKey(want) && !want.equals(failed) && !want.equals(tried)) { early=true; tried=want; break; }
                        }
                    }
                    try { wait(); } catch(InterruptedException ex) { return; }
                }
                loading=!early;
            }
            repaint();
            String error=null;
            try {
                if(want==null) error=list();
                else if(!early) load(want);
                else if(want.startsWith("page ")) page(want,true);
                else get(want);
            } catch(Refusal ex) { error=ex.getMessage(); }
            catch(OutOfMemoryError ex) { synchronized(this) { cache.clear(); order.removeAllElements(); cached=0; } error="Zu wenig Speicher."; }
            catch(SecurityException ex) { error="Zugriff auf die Fotos wurde nicht erlaubt."; }
            catch(Exception ex) { error="Keine Verbindung zum Server."; }
            synchronized(this) {
                loading=false;
                if(error!=null) {
                    if(want!=null) failed=want;
                    // The server forgets its list after a restart. It makes a new one while this one stays on the screen.
                    if(want!=null && !again && error.equals(OLD)) { again=urgent=true; refresh(true); }
                    else if(!early) problem=error;
                }
            }
            repaint();
        }
    }

    private static final String OLD="Bitte Fotos neu laden.";

    private static final class Refusal extends Exception {
        Refusal(String text) { super(text); }
    }

    /** One state of the overview. */
    private static final class Listing {
        String token,alone,place="";
        int[] cloud,local;
        String[] days;
        /** Its URLs belong to "local". */
        Camera camera;
        /** Changes with every photo that comes, goes or gets another size or time. */
        long print;
    }

    private static final String DENIED="Zugriff auf Handyfotos nicht erlaubt.";
    private static final String NOLINE="Keine Verbindung zum Server.";

    /** Without a stored overview or on request: searches the phone while the server asks Google, and waits for both. */
    private String list() throws Exception {
        if(token==null && !deep) {
            Listing old=stored();
            if(old!=null) {
                synchronized(this) { adopt(old); latest=old; }
                refresh(false);
                return null;
            }
        }
        note="Suche Fotos …";
        String reply=null, trouble=null, denied=null;
        try { reply=link.send(token==null?"gallery":"gallery new"); }
        catch(Exception ex) { trouble=NOLINE; }
        Camera found=null;
        if(Camera.possible()) try {
            found=new Camera(this);
            found.find(!deep);
            deep=false;
        } catch(SecurityException ex) { found=null; denied=DENIED; }
        if(closed) return null;
        note="Lade Fotoliste …";
        repaint();
        Listing now=null;
        if(trouble==null) try { now=both(reply,found); }
        catch(Refusal ex) { trouble=ex.getMessage(); }
        catch(Exception ex) { trouble=NOLINE; }
        if(closed) return null;
        if(now==null) {
            if(found==null || found.lines.size()==0) return trouble;
            now=new Listing();
            now.token="-";
            now.alone=trouble;
            int all=found.lines.size();
            now.cloud=new int[all];
            for(int i=0;i<all;i++) now.cloud[i]=-1;
            phone(found,now.local=new int[all],now.days=new String[all]);
            now.camera=found;
            now.print=print(found);
        } else if(denied==null) store(now);
        if(denied!=null) now.place=denied;
        synchronized(this) { adopt(now); latest=now; }
        return null;
    }

    /** Puts a state on the screen. The selected photo stays selected. Caller holds the lock. */
    private void adopt(Listing now) {
        int all=now.cloud.length;
        boolean same=all==total && now.token.equals(token);
        for(int i=0;i<all && same;i++)
            same=now.cloud[i]==cloud[i] && now.days[i].equals(days[i]) && file(now.camera,now.local[i]).equals(file(camera,local[i]));
        if(!same) {
            // At the top people want to see what is new.
            String here=index>0 && index<total?file(camera,local[index]):"";
            int at=index;
            if(here.length()>0) { for(int i=0;i<all;i++) if(file(now.camera,now.local[i]).equals(here)) at=i; }
            else if(index>0 && index<total && now.token.equals(token)) { for(int i=0;i<all;i++) if(now.cloud[i]==cloud[index]) at=i; }
            index=Math.max(0,Math.min(at,all-1));
            sizes=new int[all][];
            shown="";
            picture=null;
            rough=false;
            tried="";
        }
        big=null;
        bigIndex=-1;
        token=now.token; cloud=now.cloud; local=now.local; days=now.days;
        camera=now.camera; alone=now.alone; place=now.place;
        failed="";
        problem=null;
        total=all;
        final boolean leave=all==0 && full;
        if(leave) full=false;
        display.callSerially(new Runnable() {
            public void run() { commands(); if(leave) setFullScreenMode(false); }
        });
        repaint();
    }

    private static String file(Camera camera,int i) { return camera==null || i<0?"":(String)camera.urls.elementAt(i); }

    private static long print(Camera found) {
        long sum=0;
        for(int i=0;found!=null && i<found.lines.size();i++) sum+=(found.urls.elementAt(i)+"\t"+found.lines.elementAt(i)).hashCode()*31L+1;
        return sum;
    }

    /** Looks for changes in the background. The server is only asked if there are any, or if told to. */
    private synchronized void refresh(boolean ask) {
        must|=ask;
        if(refreshing || closed) return;
        refreshing=true;
        new Thread(new Runnable() {
            public void run() {
                while(true) {
                    try { compare(); }
                    catch(Throwable any) { trouble(NOLINE); }
                    synchronized(Gallery.this) {
                        asking=false;
                        if(closed || !must) { refreshing=false; Gallery.this.notifyAll(); break; }
                    }
                }
                repaint();
            }
        }).start();
    }

    private void compare() throws Exception {
        boolean ask, denied=false, hurry;
        int round;
        Listing base;
        synchronized(this) { ask=must; must=false; hurry=urgent; round=epoch; base=latest; }
        Camera found=null;
        if(Camera.possible()) try {
            found=new Camera(new Camera.Owner() {
                public boolean stopped() { return closed; }
                public void progress(String text,int percent) {}
            });
            found.find(true);
        } catch(SecurityException ex) {
            synchronized(this) { place=DENIED; }
            if(!ask) return;
            found=null;
            denied=true;
        }
        if(closed || base==null) return;
        if(!denied && print(found)!=base.print) {
            ask=true;
            // New photos show at once, even without the server.
            if(found!=null && base.camera!=null && !hurry) offer(patch(base,found),round);
        }
        if(!ask && !old()) return;
        asking=true;
        repaint();
        try {
            Listing now=both(link.send("gallery"),found);
            if(now==null) return;
            if(denied) now.place=DENIED;
            else store(now);
            offer(now,round);
        } catch(Refusal ex) { trouble(ex.getMessage()); }
        catch(IOException ex) { trouble(NOLINE); }
    }

    /** The stored overview stays, but says that it may be out of date. */
    private synchronized void trouble(String text) {
        if(urgent) { urgent=false; problem=text; }
        else {
            place="Nicht aktualisiert: "+text;
            // A new state that is not on the screen yet would wipe the hint.
            if(pending!=null) pending.place=place;
        }
        repaint();
    }

    private synchronized void offer(Listing now,int round) {
        if(round!=epoch) return;
        latest=pending=now;
        notifyAll();
    }

    /** The old state without vanished files and with the new ones on top. */
    private static Listing patch(Listing base,Camera found) {
        Hashtable places=new Hashtable(), before=new Hashtable();
        int count=found.urls.size(), n=0;
        for(int i=0;i<count;i++) places.put(found.urls.elementAt(i),new Integer(i));
        for(int i=0;base.camera!=null && i<base.camera.urls.size();i++) before.put(base.camera.urls.elementAt(i),"");
        int[] order=new int[count];
        String[] times=new String[count];
        phone(found,order,times);
        int most=count+base.cloud.length;
        int[] c=new int[most], l=new int[most];
        String[] d=new String[most];
        for(int i=0;i<count;i++) if(!before.containsKey(found.urls.elementAt(order[i]))) { c[n]=-1; l[n]=order[i]; d[n++]=times[i]; }
        for(int i=0;i<base.cloud.length;i++) {
            Integer at=(Integer)places.get(file(base.camera,base.local[i]));
            if(at==null && base.cloud[i]<0) continue;
            c[n]=base.cloud[i]; l[n]=at==null?-1:at.intValue(); d[n++]=base.days[i];
        }
        Listing now=new Listing();
        now.token=base.token; now.alone=base.alone;
        now.cloud=new int[n]; now.local=new int[n]; now.days=new String[n];
        System.arraycopy(c,0,now.cloud,0,n);
        System.arraycopy(l,0,now.local,0,n);
        System.arraycopy(d,0,now.days,0,n);
        now.camera=found;
        now.print=print(found);
        return now;
    }

    private static final String STORE="rh-gallery";
    private static final long DAY=86400000L;

    /** Uploading changes the overview without changing the phone. The next look asks the server. */
    static void outdated() { stamp(0); }

    private static synchronized void stamp(long time) {
        try {
            RecordStore db=RecordStore.openRecordStore(STORE,false);
            try {
                byte[] b=new byte[8];
                for(int i=0;i<8;i++) b[i]=(byte)(time>>>8*i);
                db.setRecord(2,b,0,8);
            } finally { db.closeRecordStore(); }
        } catch(Exception nothing) {}
    }

    /** Has the server not been asked for a day, or never since uploading? */
    private static synchronized boolean old() {
        long time=0;
        try {
            RecordStore db=RecordStore.openRecordStore(STORE,false);
            try {
                byte[] b=db.getRecord(2);
                for(int i=0;i<8;i++) time|=(b[i]&255L)<<8*i;
            } finally { db.closeRecordStore(); }
        } catch(Exception nothing) { return true; }
        long now=System.currentTimeMillis();
        return now<time || now-time>DAY;
    }

    private static synchronized void store(Listing now) {
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(bytes);
            out.writeUTF(now.token);
            out.writeLong(now.print);
            int files=now.camera==null?0:now.camera.urls.size();
            out.writeInt(files);
            for(int i=0;i<files;i++) out.writeUTF((String)now.camera.urls.elementAt(i));
            out.writeInt(now.cloud.length);
            for(int i=0;i<now.cloud.length;i++) { out.writeInt(now.cloud[i]); out.writeInt(now.local[i]); out.writeUTF(now.days[i]); }
            RecordStore db=RecordStore.openRecordStore(STORE,true);
            try {
                byte[] b=bytes.toByteArray();
                if(db.getNumRecords()==0) { db.addRecord(b,0,b.length); db.addRecord(new byte[8],0,8); }
                else db.setRecord(1,b,0,b.length);
            } finally { db.closeRecordStore(); }
        } catch(Exception full) { forget(); return; }
        stamp(System.currentTimeMillis());
    }

    static void forget() { try { RecordStore.deleteRecordStore(STORE); } catch(Exception nothing) {} }

    private static synchronized Listing stored() {
        try {
            RecordStore db=RecordStore.openRecordStore(STORE,false);
            try {
                DataInputStream in=new DataInputStream(new ByteArrayInputStream(db.getRecord(1)));
                Listing old=new Listing();
                old.token=in.readUTF();
                old.print=in.readLong();
                old.camera=new Camera(null);
                for(int n=in.readInt();n>0;n--) old.camera.urls.addElement(in.readUTF());
                int all=in.readInt();
                old.cloud=new int[all]; old.local=new int[all]; old.days=new String[all];
                for(int i=0;i<all;i++) {
                    old.cloud[i]=in.readInt(); old.local[i]=in.readInt(); old.days[i]=in.readUTF();
                    if(old.local[i]>=old.camera.urls.size()) return null;
                }
                return old;
            } finally { db.closeRecordStore(); }
        } catch(Exception none) { return null; }
    }

    private static int number(String text) { return text.equals("-")?-1:Integer.parseInt(text); }

    private Listing both(String reply,Camera found) throws Exception {
        int count=found==null?0:found.lines.size();
        for(int n=0;reply.equals("WAIT");n++) {
            if(n==60) throw new Refusal("Google Fotos antwortet nicht.");
            if(closed) return null;
            Thread.sleep(n<3?700:1500);
            reply=link.send("gallery");
        }
        if(reply.startsWith("E\t")) throw new Refusal(reply.substring(2));
        String[] head=PhonePlanner.split(reply,'\t');
        if(!head[0].equals("G") || head.length!=3) throw new Refusal("Server aktualisieren.");
        for(int from=0;from==0 || from<count;from+=PART) {
            StringBuffer part=new StringBuffer("G").append(from);
            for(int i=from;i<count && i<from+PART;i++) part.append('\n').append(found.lines.elementAt(i));
            reply=link.bulk(part.toString().getBytes("UTF-8"));
            if(reply.startsWith("E\t")) throw new Refusal(reply.substring(2));
            if(!reply.equals("OK")) throw new Refusal("Server aktualisieren.");
        }
        String[][] rows=null;
        for(int at=0;rows==null || at<rows.length;) {
            if(closed) return null;
            String text=new String(link.fetch("gallery mix "+head[1]+" "+count+" "+at),"UTF-8");
            if(text.startsWith("E\t")) throw new Refusal(text.substring(2));
            String[] lines=PhonePlanner.split(text,'\n');
            if(!lines[0].startsWith("M\t")) throw new Refusal("Server aktualisieren.");
            int all=Integer.parseInt(lines[0].substring(2));
            if(rows==null) rows=new String[all][];
            if(all!=rows.length || lines.length<2 && all>0 || at+lines.length-1>all) throw new Refusal(OLD);
            for(int i=1;i<lines.length;i++) {
                rows[at]=PhonePlanner.split(lines[i],' ');
                if(rows[at++].length!=3) throw new Refusal("Server aktualisieren.");
            }
        }
        Listing now=new Listing();
        now.token=head[1];
        now.camera=found;
        now.print=print(found);
        now.cloud=new int[rows.length]; now.local=new int[rows.length]; now.days=new String[rows.length];
        for(int i=0;i<rows.length;i++) { now.cloud[i]=number(rows[i][0]); now.local[i]=number(rows[i][1]); now.days[i]=rows[i][2]; }
        return now;
    }

    private static final int PART=400;

    /** Without the server: newest first by the time of the files. */
    private static void phone(Camera found,int[] order,String[] days) {
        int n=order.length;
        long[] time=new long[n];
        for(int i=0;i<n;i++) {
            long t=Long.parseLong(PhonePlanner.split((String)found.lines.elementAt(i),'\t')[2]);
            int at=i;
            for(;at>0 && time[at-1]<t;at--) { time[at]=time[at-1]; order[at]=order[at-1]; }
            time[at]=t;
            order[at]=i;
        }
        Calendar day=Calendar.getInstance();
        for(int i=0;i<n;i++) {
            day.setTime(new Date(time[i]*1000));
            int d=day.get(Calendar.DAY_OF_MONTH), m=day.get(Calendar.MONTH)+1;
            days[i]=time[i]==0?"":(d<10?"0":"")+d+(m<10?".0":".")+m+"."+day.get(Calendar.YEAR);
        }
    }

    /** Brings the wanted picture to the screen. False if something else is wanted by now. */
    private boolean load(String want) throws Exception {
        if(want.startsWith("page ")) return page(want,false);
        if(want.startsWith("photo ")) return photo(want);
        byte[] data=get(want);
        int cut=cut(data);
        String[] head=PhonePlanner.split(new String(data,0,cut,"UTF-8"),'\t');
        int i=-1, id=Integer.parseInt(PhonePlanner.split(want,' ')[3]);
        for(int k=0;k<cloud.length && i<0;k++) if(cloud[k]==id) i=k;
        if(head.length==3 && i>=0) sizes[i]=new int[]{Integer.parseInt(head[1]),Integer.parseInt(head[2])};
        show(Image.createImage(data,cut+1,data.length-cut-1),want,false);
        return true;
    }

    private static int cut(byte[] data) {
        int cut=0;
        while(data[cut]!='\n') cut++;
        return cut;
    }

    private synchronized void show(Image image,String want,boolean draft) {
        // Never a draft of something the user has already left.
        if(draft && !want.equals(need())) return;
        picture=image;
        rough=draft;
        if(!draft) { shown=want; problem=null; again=false; }
        repaint();
    }

    /** Previews: from the phone if possible, the others together in one request. */
    private boolean page(String want,boolean early) throws Exception {
        String[] part=PhonePlanner.split(want,' ');
        int first=Integer.parseInt(part[2]), tile=Integer.parseInt(part[3]), n=Math.min(COLUMNS*ROWS,total-first);
        Image page=early?null:Image.createImage(COLUMNS*tile,ROWS*tile);
        Graphics g=early?null:page.getGraphics();
        if(!early) {
            g.setColor(BACK);
            g.fillRect(0,0,COLUMNS*tile,ROWS*tile);
            g.setColor(EMPTY);
            for(int i=0;i<n;i++) g.fillRect(i%COLUMNS*tile+1,i/COLUMNS*tile+1,tile-2,tile-2);
        }
        StringBuffer ask=new StringBuffer();
        int[] slots=new int[n];
        int missing=0;
        int[] square=early?null:new int[(tile-2)*(tile-2)];
        for(int i=0;i<n;i++) {
            int row=first+i;
            byte[] small=local[row]<0?NONE:preview(row);
            if(closed || !want.equals(early?next():need())) return false;
            if(small.length==0) {
                if(cloud[row]>=0) { slots[missing++]=i; ask.append(' ').append(cloud[row]); }
                else if(!early) {
                    g.setColor(SOFT);
                    g.setFont(normal);
                    g.drawString("Foto",i%COLUMNS*tile+tile/2,i/COLUMNS*tile+(tile-normal.getHeight())/2,Graphics.HCENTER|Graphics.TOP);
                }
            } else if(!early) {
                try { square(g,small,1+i%COLUMNS*tile,1+i/COLUMNS*tile,tile-2,square); }
                catch(RuntimeException broken) {}
                show(Image.createImage(page),want,true);
            }
        }
        if(missing>0) {
            byte[] data=get("gallery tiles "+token+" "+tile+ask);
            if(early) return true;
            int cut=cut(data);
            Image image=Image.createImage(data,cut+1,data.length-cut-1);
            for(int k=0;k<missing;k++) {
                int x=slots[k]%COLUMNS*tile, y=slots[k]/COLUMNS*tile;
                g.setClip(x,y,tile,tile);
                g.drawImage(image,x-k%COLUMNS*tile,y-k/COLUMNS*tile,Graphics.LEFT|Graphics.TOP);
            }
            g.setClip(0,0,COLUMNS*tile,ROWS*tile);
        }
        if(!early) show(page,want,false);
        return true;
    }

    private static final byte[] NONE=new byte[0];

    /** The small picture the camera has put into the photo. First byte: orientation. Empty if there is none. */
    private byte[] preview(int row) {
        String key="t"+file(camera,local[row]);
        synchronized(this) {
            byte[] old=(byte[])cache.get(key);
            if(old!=null) return old;
        }
        byte[] out=NONE;
        try {
            try {
                Jpeg photo=new Jpeg(camera.read((String)camera.urls.elementAt(local[row])));
                photo.head(true);
                if(photo.thumb!=null) {
                    out=new byte[photo.thumb.length+1];
                    out[0]=(byte)photo.orientation;
                    System.arraycopy(photo.thumb,0,out,1,photo.thumb.length);
                }
            } finally { camera.close(); }
        } catch(IOException unreadable) {}
        keep(key,out);
        return out;
    }

    private static int[] pixels(Image image) {
        int w=image.getWidth(), h=image.getHeight();
        int[] out=new int[w*h];
        image.getRGB(out,0,w,0,0,w,h);
        return out;
    }

    /** Fills the square, the longer side is cut. */
    private static void square(Graphics g,byte[] small,int x,int y,int side,int[] buffer) {
        Image image=Image.createImage(small,1,small.length-1);
        int w=image.getWidth(), h=image.getHeight(), box=side*Math.max(w,h)/Math.min(w,h)+1;
        int[] all=pixels(image);
        boolean swap=small[0]>4;
        int uw=swap?h:w, uh=swap?w:h;
        // One axis at a time: the part of the enlarged picture around its middle.
        int left=uw>uh?(box-side)/2:0, top=uh>uw?(box-side)/2:0;
        int[] cut=new int[side*side];
        for(int v=0;v<side;v++) for(int u=0;u<side;u++) {
            int px=Math.min(uw-1,(left+u)*uw/(uw>uh?box:side)), py=Math.min(uh-1,(top+v)*uh/(uh>uw?box:side)), t;
            int o=small[0];
            if(o==2 || o==3) px=w-1-px;
            if(o==3 || o==4) py=h-1-py;
            if(swap) {
                t=px; px=py; py=t;
                if(o==7 || o==8) px=w-1-px;
                if(o==6 || o==7) py=h-1-py;
            }
            cut[v*side+u]=0xff000000|all[py*w+px];
        }
        g.drawRGB(cut,0,side,x,y,side,side,false);
    }

    /** A photo that is only on the phone, first its preview, then sharp. */
    private boolean photo(String want) throws Exception {
        String[] part=PhonePlanner.split(want,' ');
        int file=Integer.parseInt(part[2]);
        if(bigIndex!=file) {
            int row=index;
            if(!full || local[row]!=file) return false;
            big=null;
            bigIndex=-1;
            byte[] small=preview(row);
            if(small.length>0) try {
                Image image=Image.createImage(small,1,small.length-1);
                show(render(pixels(image),image.getWidth(),image.getHeight(),small[0],part),want,true);
            } catch(RuntimeException broken) {}
            Jpeg photo;
            decoding=row;
            try {
                String url=(String)camera.urls.elementAt(file);
                photo=new Jpeg(camera.read(url));
                photo.head(false);
                if(Jpeg.small(photo.width,photo.height)) {
                    camera.close();
                    Image image=Image.createImage(camera.read(url));
                    photo.pixelWidth=image.getWidth();
                    photo.pixelHeight=image.getHeight();
                    photo.pixels=pixels(image);
                } else {
                    if(!photo.fits()) throw new Refusal("Dieses Foto kann die App nicht anzeigen.");
                    if(!photo.decode(this)) return false;
                }
            } catch(IOException ex) { throw new Refusal("Foto nicht lesbar."); }
            finally { decoding=-1; camera.close(); }
            photo.thumb=null;
            boolean swap=photo.orientation>4;
            synchronized(this) { sizes[row]=swap?new int[]{photo.height,photo.width}:new int[]{photo.width,photo.height}; }
            big=photo;
            bigIndex=file;
            if(!want.equals(need())) return false;
        }
        show(render(big.pixels,big.pixelWidth,big.pixelHeight,big.orientation,part),want,false);
        return true;
    }

    private static Image render(int[] from,int w,int h,int orientation,String[] part) {
        int[] n=new int[6];
        for(int i=0;i<6;i++) n[i]=Integer.parseInt(part[3+i]);
        int[] out=new int[n[0]*n[1]];
        int[] size=Jpeg.render(from,w,h,n[2]==1?Jpeg.turned(orientation):orientation,n[0],n[1],n[3],n[4],n[5],out);
        return Image.createRGBImage(out,size[0],size[1],false);
    }

    private byte[] get(String want) throws Exception {
        synchronized(this) {
            byte[] old=(byte[])cache.get(want);
            if(old!=null) return old;
        }
        byte[] data=link.fetch(want);
        if(data.length>1 && data[0]=='E' && data[1]=='\t') throw new Refusal(new String(data,2,data.length-2,"UTF-8"));
        if(data.length<4 || data[0]!='S' && data[0]!='I') throw new Refusal("Server aktualisieren.");
        keep(want,data);
        return data;
    }

    private synchronized void keep(String want,byte[] data) {
        cache.put(want,data);
        order.addElement(want);
        cached+=data.length;
        while(cached>KEEP && order.size()>1) {
            byte[] gone=(byte[])cache.remove(order.elementAt(0));
            order.removeElementAt(0);
            if(gone!=null) cached-=gone.length;
        }
    }

    private void commands() {
        removeCommand(look); removeCommand(larger);
        if(total>0) addCommand(full?larger:look);
    }

    /** The picture of another view must not stay as if it were the new one. */
    private void change() {
        failed="";
        problem=null;
        notifyAll();
        repaint();
    }

    private void full(boolean on) {
        full=on;
        zoom=1;
        picture=null;
        rough=false;
        shown="";
        commands();
        setFullScreenMode(on);
        synchronized(this) { change(); }
    }

    public void commandAction(Command c,Displayable d) {
        if(c==back) {
            if(full && zoom>1) synchronized(this) { zoom=1; change(); }
            else if(full) full(false);
            else {
                synchronized(this) { closed=true; notifyAll(); }
                display.setCurrent(home);
            }
        } else if(c==options) options();
        else if(c==look) { if(!full && total>0) full(true); }
        else if(c==larger) zoom();
    }

    private void again() {
        synchronized(this) { problem=null; again=false; renew=token!=null; change(); }
    }

    private void zoom() {
        // The middle key may arrive as key and as command.
        long now=System.currentTimeMillis();
        if(!full || total<1 || now-pressed<250) return;
        pressed=now;
        synchronized(this) {
            zoom=zoom==4?1:zoom*2;
            stepX=steps(0)/2;
            stepY=steps(1)/2;
            change();
        }
    }

    private void rotate() {
        if(!full) return;
        synchronized(this) { turn=1-turn; zoom=1; change(); }
    }

    protected void keyPressed(int key) {
        if(key==KEY_NUM0) { if(full) rotate(); else { deep=true; again(); } return; }
        if(total<1) return;
        int a=getGameAction(key);
        if(key==KEY_NUM5 || a==FIRE) {
            if(full) zoom();
            else { pressed=System.currentTimeMillis(); full(true); }
            return;
        }
        int x=a==LEFT?-1:a==RIGHT?1:0, y=a==UP?-1:a==DOWN?1:0;
        if(x==0 && y==0) return;
        synchronized(this) {
            if(full && zoom>1) {
                stepX=Math.max(0,Math.min(steps(0),stepX+x));
                stepY=Math.max(0,Math.min(steps(1),stepY+y));
            } else {
                int to=index+x+(full?0:COLUMNS*y);
                if(!full && y>0 && to>=total && offset(total-1)>offset(index)) to=total-1;
                if(to<0 || to>=total) return;
                if(full && x!=0) ahead=x;
                index=to;
                rough=false;
                if(full) picture=null;
            }
            change();
        }
    }

    protected void keyRepeated(int key) {
        int a=getGameAction(key);
        if(key!=KEY_NUM5 && key!=KEY_NUM0 && a!=FIRE) keyPressed(key);
    }

    protected void sizeChanged(int w,int h) { synchronized(this) { notifyAll(); } repaint(); }

    /** Not uploaded yet: arrow upwards in a dot. */
    private static void mark(Graphics g,int x,int y,int size) {
        int middle=x+size/2;
        g.setColor(0);
        g.fillArc(x-1,y-1,size+2,size+2,0,360);
        g.setColor(MARK);
        g.fillArc(x,y,size,size,0,360);
        g.setColor(0);
        g.fillTriangle(middle,y+2,x+2,y+7,x+size-2,y+7);
        g.fillRect(middle-1,y+6,3,size-9);
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    synchronized void draw(Graphics g,int w,int h) {
        Image image=picture;
        boolean current=total>0 && shown.equals(need());
        int line=line();
        String day=index<days.length && days[index]!=null?days[index]:"";
        if(full) {
            g.setColor(0);
            g.fillRect(0,0,w,h);
            if(image!=null) g.drawImage(image,w/2,h/2,Graphics.HCENTER|Graphics.VCENTER);
            boolean only=current && alone==null && cloud[index]<0;
            if(only) mark(g,w-18,4,14);
            boolean room=image!=null && (h-image.getHeight())/2>line+4;
            if(current && !room) return;
            g.setColor(0x101c30);
            g.fillRect(0,h-line-5,w,line+5);
            String text=problem!=null?problem:total<1?"Lade Fotoliste …":!current?"Lade "+(index+1)+"/"+total+" …":(index+1)+"/"+total+"  "+day;
            if(problem==null && image!=null && !current && total>0 && cloud[index]<0 && rough) text="Wird scharf …";
            String keys=problem!=null?"":zoom>1?"5 Zoom":"5 Zoom  0 Drehen";
            int kw=normal.stringWidth(keys);
            Departures.label(g,normal,text,5,h-line-2,w-kw-15,problem!=null?0xffb345:0xffffff);
            Departures.label(g,normal,keys,w-kw-5,h-line-2,kw,SOFT);
            return;
        }
        g.setColor(BACK);
        g.fillRect(0,0,w,h);
        Departures.label(g,bold,asking?"Fotos  aktualisiere …":"Fotos",6,3,w-70,0xffffff);
        if(total>0) {
            String count=(index+1)+"/"+total;
            int cw=normal.stringWidth(count);
            Departures.label(g,normal,count,w-cw-6,3,cw,SOFT);
        }
        int tile=tile(w,h), left=(w-COLUMNS*tile)/2, top=line+5;
        if(total>0) {
            int first=offset(index), here=Math.min(COLUMNS*ROWS,total-first);
            if(image!=null && (current || rough)) g.drawImage(image,left,top,Graphics.LEFT|Graphics.TOP);
            else {
                g.setColor(EMPTY);
                for(int i=0;i<here;i++) g.fillRect(left+i%COLUMNS*tile+1,top+i/COLUMNS*tile+1,tile-2,tile-2);
            }
            if(alone==null) for(int i=0;i<here;i++) if(cloud[first+i]<0) mark(g,left+(i%COLUMNS+1)*tile-19,top+i/COLUMNS*tile+5,14);
            int at=index-first, x=left+at%COLUMNS*tile, y=top+at/COLUMNS*tile;
            g.setColor(0xffc650);
            for(int i=0;i<3;i++) g.drawRect(x+i,y+i,tile-1-2*i,tile-1-2*i);
        } else {
            String text=problem!=null?problem:total==0?"Noch keine Fotos. "+place:note==null?"Suche Fotos …":note;
            HomeRoute.wrap(g,normal,text,10,top+15,w-20,line);
        }
        String extra=total<1?"":alone!=null?alone:cloud[index]<0?day+"  nur auf dem Handy":place.length()>0?place:day;
        String foot=total<1?(problem==null?"":"0  Neu laden"):problem!=null?problem:!current && !rough?"Lade Vorschau …":extra;
        Departures.label(g,normal,foot,6,h-line-3,w-12,problem!=null && total>0?0xffb345:SOFT);
    }
}
