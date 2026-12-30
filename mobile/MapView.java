import java.util.*;
import javax.microedition.lcdui.*;
import javax.microedition.lcdui.game.Sprite;

/** Draws one offline map. All positions are world pixels at zoom 16. */
final class MapView extends Canvas implements Runnable {
    private static final int DEEP=17,LAND=0xf6f3ec, NONE=0xd4d4d4, TILE=256;
    private final Maps owner;
    final MapStore.Area area;
    int cx,cy,zoom;
    private final boolean hike;
    private final Font small=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private final Hashtable tiles=new Hashtable();
    private final Vector order=new Vector();
    private int room=14,wide,high;
    private boolean closed;
    private int scaleAt=-1,micro=1;
    private long retry;
    private int pause=5000,received;
    private Object track;
    boolean follow,fixed;
    private boolean arrived;
    int gx,gy;
    private int accuracy;
    private float speed,course=-1;
    String note;
    private long noteUntil;
    String pin;
    int px,py;
    private int[] sx,sy;
    private String[] stops;
    private String source;
    int selected=-1;
    /** 90 or 270 if the map is drawn sideways, because the phone lies on its side. */
    private int turned;
    private Image sideways;

    /** A phone that turns its own screen needs no help. */
    private int side() { return getWidth()>getHeight()?0:turned; }

    /** Size of the picture as the user sees it. */
    private int across() { return side()==0?getWidth():getHeight(); }

    private int down() { return side()==0?getHeight():getWidth(); }

    void turn(int to) {
        if(to==turned || closed) return;
        turned=to;
        sideways=null;
        // The softkey labels would stand upright. The keys still work.
        setFullScreenMode(to!=0);
        wake(true);
    }

    // A window includes a margin around the display. Never persist the GPS trail.
    private final Vector windows=new Vector();
    private Timer stopTimer;
    private Window current;
    private volatile Window pending;
    private Window failedWindow;
    private volatile long nextLookup;
    private boolean visible,manualStop;
    String stopToken;

    private final class Window extends TimerTask {
        final int x=cx,y=cy;
        final int w=Math.min(65536,back(across(),zoom));
        final int h=Math.min(65536,back(down(),zoom));
        // At low zoom the provider's 1.1 km search is smaller than the screen.
        final int radius=Math.max(1,450000000/micro());
        int[] xs,ys;
        String[] names;
        String provider,token;
        volatile boolean started;

        boolean covers() {
            int dx=Math.abs(cx-x),dy=Math.abs(cy-y);
            return dx<=radius && dy<=radius &&
                dx+Math.min(radius,back(across()/2,zoom))<=w &&
                dy+Math.min(radius,back(down()/2,zoom))<=h;
        }

        public void run() {
            if(pending!=this) return;
            String error=null;
            try {
                String data;
                synchronized(owner.link) {
                    if(pending!=this) return;
                    started=true;
                    nextLookup=System.currentTimeMillis()+1800;
                    data=owner.link.send("stops2 "+x+" "+y+" "+w+" "+h);
                }
                String[] rows=PhonePlanner.split(data,'\n');
                String[] head=PhonePlanner.split(rows[0],'\t');
                if(head.length!=3 || !head[0].equals("S") || rows.length>51)
                    error=data.startsWith("E\t")?data.substring(2):"Bitte Server aktualisieren.";
                else {
                    token=head[1]; provider=head[2];
                    xs=new int[rows.length-1]; ys=new int[xs.length]; names=new String[xs.length];
                    for(int i=0;i<xs.length;i++) {
                        String[] fields=PhonePlanner.split(rows[i+1],'\t');
                        xs[i]=Integer.parseInt(fields[0]); ys[i]=Integer.parseInt(fields[1]); names[i]=fields[2];
                    }
                }
            } catch(Exception offline) { error="Haltestellen nicht erreichbar."; }
            catch(OutOfMemoryError full) { error="Zu wenig Speicher."; }
            final String message=error;
            final Window result=this;
            owner.later(new Runnable() {
                public void run() {
                    if(pending!=result || closed) return;
                    pending=null;
                    if(message!=null) {
                        failedWindow=result;
                        say(message);
                    } else {
                        failedWindow=null;
                        windows.insertElementAt(result,0);
                        if(windows.size()>6) windows.removeElementAt(6);
                        if(result.covers()) apply(result);
                        else lookup(false);
                    }
                }
            });
        }
    }

    private void apply(Window window) {
        current=window;
        source=window.provider; stopToken=window.token;
        merge();
    }

    // ---- shops in the same layer

    /** Letters of Maps.GROUPS to show. */
    String kinds="";
    boolean onlyOpen;
    private Vector shops=new Vector();
    /** Shop of each marker, null for a stop. Stops come first, so that their index is the server's. */
    private PlaceList.Place[] rows;
    private int shopX,shopY;
    /** Around shopX, shopY everything is known this far, in pixels at zoom 16. -1: nothing yet. */
    private long shopReach=-1;
    private boolean shopFailed;
    private Load loading;

    private final class Load implements Runnable,MapStore.Asker {
        volatile boolean stop;

        public boolean stopped() { return stop || closed; }

        public void note(String text) {}

        public void run() {
            Vector all=new Vector();
            String error=null;
            long reach=Long.MAX_VALUE;
            int x=cx,y=cy;
            try {
                // Moving on usually takes several steps.
                Thread.sleep(500);
                if(stopped()) return;
                x=cx; y=cy;
                boolean remote=owner.remote(x,y);
                if(!remote && !area.shops()) throw new java.io.IOException("Hier sind keine Läden gespeichert.");
                int limit=Math.max(15,Math.min(50,150/kinds.length()));
                String[] holidays={""};
                for(int k=0;k<kinds.length() && !stopped();k++) {
                    char kind=kinds.charAt(k);
                    Vector found;
                    if(remote) {
                        // The server sends the nearest 100, open or not. Beyond the last one there may be more.
                        found=MapStore.remotePlaces(owner.link,kind,"",x,y,false,100,holidays,this);
                        if(found.size()>=100) reach=Math.min(reach,far(found));
                        for(int i=found.size()-1;i>=0 && onlyOpen;i--) if(((PlaceList.Place)found.elementAt(i)).now.state<=0) found.removeElementAt(i);
                        if(found.size()>limit) found.setSize(limit);
                    } else found=MapStore.places(area,kind,"",x,y,onlyOpen,limit,holidays,this);
                    for(int i=0;i<found.size();i++) all.addElement(found.elementAt(i));
                    if(found.size()>=limit) reach=Math.min(reach,far(found));
                }
                // The server knows about 4 km around.
                if(remote) reach=Math.min(reach,2500000000L/Math.max(1,micro));
            } catch(java.io.IOException ex) { error=ex.getMessage()!=null && ex.getMessage().indexOf(' ')>0?ex.getMessage():"Läden nicht erreichbar."; }
            catch(SecurityException ex) { error="Netz- und Dateizugriff erlauben."; }
            catch(OutOfMemoryError full) { all=new Vector(); error="Zu wenig Speicher."; }
            catch(Throwable ex) { error="Läden nicht erreichbar."; }
            final Vector result=all;
            final String message=error;
            final long far=reach;
            final int ax=x,ay=y;
            owner.later(new Runnable() {
                public void run() {
                    if(loading!=Load.this || closed) return;
                    loading=null;
                    shopX=ax; shopY=ay;
                    shopFailed=message!=null;
                    if(shopFailed) {
                        // The old ones stay. Only another place is worth another try.
                        shopReach=0;
                        say(message);
                    } else {
                        shops=result;
                        shopReach=far;
                        merge();
                        shopLookup(false);
                    }
                }
            });
        }
    }

    private static long far(Vector sorted) { return (long)Math.sqrt(((PlaceList.Place)sorted.lastElement()).distance); }

    private void stopLoading() {
        if(loading!=null) loading.stop=true;
        loading=null;
    }

    private void shopLookup(boolean force) {
        if(kinds.length()==0 || !visible || closed) return;
        if(force) { stopLoading(); shopReach=-1; }
        if(loading!=null) return;
        if(shopReach>=0) {
            long half=Math.max(back(across(),zoom),back(down(),zoom))/2,moved=Math.max(Math.abs(cx-shopX),Math.abs(cy-shopY));
            // Where shops are dense only the nearest are known. A small move is no reason to ask again.
            if(moved<=Math.max(shopReach-half,Math.max(shopReach,shopFailed?half:0)/4)) return;
        }
        loading=new Load();
        new Thread(loading).start();
        repaint();
    }

    /** Shows exactly these kinds. */
    void showShops(String wanted,boolean open) {
        if(wanted.equals(kinds) && open==onlyOpen) return;
        stopLoading();
        kinds=wanted;
        onlyOpen=open;
        shopReach=-1;
        shopFailed=false;
        // What is known and still wanted stays until the answer arrives.
        Vector keep=new Vector();
        for(int i=0;i<shops.size();i++) {
            PlaceList.Place p=(PlaceList.Place)shops.elementAt(i);
            if(wanted.indexOf(p.group)>=0 && (!open || p.now.state>0)) keep.addElement(p);
        }
        shops=keep;
        merge();
        shopLookup(false);
    }

    boolean layers() { return stopTimer!=null || kinds.length()>0; }

    /** After the user asks, or when the network was switched. */
    void reload() {
        if(stopTimer!=null) { refreshStops=true; if(visible) { lookup(true); refreshStops=false; } }
        if(kinds.length()>0) { shopReach=-1; shopLookup(true); }
    }

    Vector shops() { return shops; }

    /** The selected shop, or null. */
    PlaceList.Place shop() { return selected<0 || rows==null?null:rows[selected]; }

    /** Puts stops and shops into one list of markers. A selection by hand stays. */
    private void merge() {
        String old=manualStop && selected>=0?sx[selected]+" "+sy[selected]+" "+stops[selected]:null;
        int n=stopTimer!=null && current!=null?current.names.length:0,all=n+shops.size();
        if(!layers()) { sx=sy=null; stops=null; rows=null; }
        else {
            int[] x=new int[all],y=new int[all];
            String[] names=new String[all];
            PlaceList.Place[] places=new PlaceList.Place[all];
            for(int i=0;i<n;i++) { x[i]=current.xs[i]; y[i]=current.ys[i]; names[i]=current.names[i]; }
            for(int i=n;i<all;i++) {
                PlaceList.Place p=places[i]=(PlaceList.Place)shops.elementAt(i-n);
                x[i]=p.x; y[i]=p.y; names[i]=p.name;
            }
            sx=x; sy=y; stops=names; rows=places;
        }
        selected=-1;
        if(old!=null && stops!=null) for(int i=0;i<all;i++) if(old.equals(sx[i]+" "+sy[i]+" "+stops[i]) && visibleStop(i)) selected=i;
        if(selected<0) nearestStop();
        else owner.selection();
        repaint();
    }

    // ---- stops

    private void cancelLookup() {
        Window old=pending;
        pending=null;
        if(old!=null) old.cancel();
    }

    private void lookup(boolean force) {
        if(stopTimer==null || !visible || closed) return;
        if(!force) {
            if(current!=null && current.covers()) { cancelLookup(); return; }
            for(int i=0;i<windows.size();i++) {
                Window window=(Window)windows.elementAt(i);
                if(window.covers()) { cancelLookup(); apply(window); return; }
            }
            if(pending!=null && pending.covers()) return;
            if(failedWindow!=null && failedWindow.covers()) return;
        }
        cancelLookup();
        failedWindow=null;
        long now=System.currentTimeMillis();
        long delay=force?0:Math.min(1800L,Math.max(650L,nextLookup-now));
        pending=new Window();
        stopTimer.schedule(pending,delay);
        repaint();
    }

    boolean hasStops() { return stopTimer!=null; }

    void enableStops() {
        if(stopTimer==null) {
            stopTimer=new Timer();
            merge();
        }
        failedWindow=null;
        note=null;
        refreshStops=true;
        if(visible) { lookup(true); refreshStops=false; }
    }

    private boolean refreshStops;

    protected void showNotify() {
        visible=true;
        lookup(refreshStops);
        refreshStops=false;
        shopLookup(false);
    }

    protected void hideNotify() {
        visible=false;
        // A native network permission dialog may briefly obscure the map.
        if(pending!=null && !pending.started) cancelLookup();
    }

    void hideStops() {
        cancelLookup();
        if(stopTimer!=null) stopTimer.cancel();
        stopTimer=null;
        windows.removeAllElements();
        failedWindow=current=null;
        refreshStops=false;
        manualStop=false;
        merge();
    }

    private boolean visibleStop(int i) {
        return Math.abs(at(sx[i]-cx,zoom))<across()/2 && Math.abs(at(sy[i]-cy,zoom))<down()/2;
    }

    private void nearestStop() {
        manualStop=false;
        selected=-1;
        long best=Long.MAX_VALUE;
        if(stops!=null) for(int i=0;i<stops.length;i++) if(visibleStop(i)) {
            long x=sx[i]-cx,y=sy[i]-cy,d=x*x+y*y;
            if(d<best) { best=d; selected=i; }
        }
        owner.selection();
    }

    private void cycleStop(int step) {
        int i=selected;
        for(int n=0;n<stops.length;n++) {
            i=(i+step+stops.length)%stops.length;
            if(visibleStop(i)) { selected=i; manualStop=true; note=null; owner.selection(); repaint(); return; }
        }
    }

    void middle() {
        if(stops==null) locate();
        else if(shop()!=null) owner.details(shop());
        else if(selected>=0) owner.rides(0);
        else say(pending!=null || loading!=null?"Lade …":"Hier ist nichts eingeblendet. Karte verschieben.");
    }

    private void drawStops(Graphics g,int x,int y,int w,int h) {
        for(int i=stops.length-1;i>=-1;i--) {
            int k=i<0?selected:i;
            if(k<0 || (i>=0 && i==selected)) continue;
            int u=at(sx[k],zoom)-x,v=at(sy[k],zoom)-y,r=i<0?10:6;
            if(u<0 || v<0 || u>=w || v>=h) continue;
            if(rows[k]!=null) { ShopIcon.draw(g,rows[k],u,v,i<0); continue; }
            g.setColor(i<0?0x143a77:0x006943); g.fillArc(u-r,v-r,2*r,2*r,0,360);
            g.setColor(i<0?0xffffff:0xffe251); g.fillArc(u-r+2,v-r+2,2*r-4,2*r-4,0,360);
            g.setColor(i<0?0x143a77:0x006943);
            int b=i<0?4:2;
            g.fillRect(u-b,v-b,2,2*b+1); g.fillRect(u+b-1,v-b,2,2*b+1);
            g.drawLine(u-b,v,u+b,v);
        }
        int base=selected>=0 && sy[selected]>cy?0:h-small.getHeight()-4;
        g.setColor(0x0d1528); g.fillRect(0,base,w,small.getHeight()+4);
        g.setFont(small); g.setColor(0xffe251);
        g.drawString(pending!=null || loading!=null?"Lade …":selected>=0?"7 / 9  Wechseln":failedWindow!=null || shopFailed?"Neu laden über Optionen":"Nichts im Bild",4,base+2,Graphics.LEFT|Graphics.TOP);
        g.setColor(0xffffff);
        if(selected>=0) g.drawString(shop()!=null?"© OpenStreetMap":source,w-4,base+2,Graphics.RIGHT|Graphics.TOP);
    }

    MapView(Maps owner,MapStore.Area area) {
        this.owner=owner; this.area=area; hike=area.hike;
        wide=getWidth(); high=getHeight();
        if(area.viewZoom>=10 && area.viewZoom<=top()) { cx=area.viewX; cy=area.viewY; zoom=area.viewZoom; }
        else whole(240);
        if(!"".equals(area.version)) return;
        say("Karte ist noch unvollständig");
    }

    /** From zoom 16 to another zoom and back. */
    private static int at(int v,int z) { return z>16?v<<z-16:v>>16-z; }

    private static int back(int v,int z) { return z>16?v>>z-16:v<<16-z; }

    /** An enlarged piece of a coarser tile, shown until the real one arrives. */
    private static final class Rough {
        final Image image;
        Rough(Image image) { this.image=image; }
    }

    private Rough rough(int[] t) {
        for(int s=1;s<4 && t[0]-s>=10;s++) {
            int z=t[0]-s,x=t[1]>>s,y=t[2]>>s;
            Object have;
            synchronized(this) { have=tiles.get(key(z,x,y)); }
            Image im=have instanceof Image?(Image)have:null;
            if(im==null) try { im=owner.store.tile(area,z,x,y); } catch(Exception missing) {}
            if(im==null) im=owner.store.kept(hike,z,x,y,false);
            if(im==null) continue;
            int n=TILE>>s;
            int[] from=new int[n*n],to=new int[TILE*TILE];
            im.getRGB(from,0,n,(t[1]-(x<<s))*n,(t[2]-(y<<s))*n,n,n);
            for(int i=0,p=0;i<TILE;i++) for(int k=0;k<TILE;k++) to[p++]=from[(i>>s)*n+(k>>s)];
            return new Rough(Image.createRGBImage(to,TILE,TILE,false));
        }
        return null;
    }

    void begin() {
        new Thread(this).start();
        if(owner.link!=null) new Thread(new Runnable() { public void run() { network(); } }).start();
    }

    boolean online() { return owner.link!=null && (area==owner.store.live || owner.store.online); }

    /** Only offline maps end somewhere. */
    private boolean endless() { return online() || area==owner.store.live; }

    private int top() { return online()?DEEP:area.max; }

    /** After switching the network on or off. */
    void refresh() {
        synchronized(this) {
            for(int i=order.size()-1;i>=0;i--) if(!(tiles.get(order.elementAt(i)) instanceof Image)) {
                tiles.remove(order.elementAt(i));
                order.removeElementAt(i);
            }
            retry=0;
        }
        zoom=Math.min(zoom,top());
        if(kinds.length()>0) shopReach=-1;
        wake();
    }

    String received() { return (received+512)/1024+" KB"; }

    /** Micrometres per pixel at zoom 16. Online the latitude may change a lot. */
    private int micro() {
        if(!endless()) return Math.max(1,area.micro);
        if(scaleAt<0 || Math.abs(cy-scaleAt)>20000) {
            double v=Math.PI*(1-2.0*cy/(1<<24)),e=1+v/1024+v*v/2097152;
            for(int i=0;i<10;i++) e*=e;
            micro=(int)(40075016.686/(1<<24)*1000000*2/(e+1/e));
            scaleAt=cy;
        }
        return Math.max(1,micro);
    }

    synchronized void close() {
        closed=true;
        stopLoading();
        kinds="";
        shops=new Vector();
        hideStops();
        untrack();
        tiles.clear();
        order.removeAllElements();
        notifyAll();
    }

    void say(String text) { note=text; noteUntil=System.currentTimeMillis()+5000; repaint(); }

    private void whole(int width) {
        if(area==owner.store.live) { zoom=12; return; }
        cx=area.x; cy=area.y;
        zoom=area.max;
        while(zoom>10 && 2*area.reach()>>16-zoom>width) zoom--;
    }

    void whole() { follow=false; whole(Math.min(across(),down())); wake(); }

    void show(String name,int x,int y) {
        follow=false;
        pin=name; px=x; py=y; cx=x; cy=y;
        zoom=Math.min(top(),Math.max(zoom,15));
        wake();
    }

    private void wake() { wake(false); }

    private void wake(boolean gpsFix) {
        int reach=area.reach()*5/4;
        if(endless()) {
            cx=Math.max(0,Math.min((1<<24)-1,cx));
            cy=Math.max(0,Math.min((1<<24)-1,cy));
        } else {
            cx=Math.max(area.x-reach,Math.min(area.x+reach,cx));
            cy=Math.max(area.y-reach,Math.min(area.y+reach,cy));
        }
        // A new GPS fix must not undo the user's 7/9 selection.
        if(!gpsFix || !manualStop || selected<0 || !visibleStop(selected)) nearestStop();
        lookup(false);
        shopLookup(false);
        synchronized(this) { notifyAll(); }
        repaint();
    }

    // ---- keys

    protected void keyPressed(int key) {
        if(key==KEY_NUM1 || key==KEY_STAR || key==-37) { closer(-1); return; }
        if(key==KEY_NUM3 || key==KEY_POUND || key==-36) { closer(1); return; }
        if(key==KEY_NUM0) { whole(); return; }
        if(stops!=null && (key==KEY_NUM7 || key==KEY_NUM9)) { cycleStop(key==KEY_NUM7?-1:1); return; }
        if(key==KEY_NUM5) { locate(); return; }
        int dx=key==KEY_NUM4?-1:key==KEY_NUM6?1:0,dy=key==KEY_NUM2?-1:key==KEY_NUM8?1:0;
        if(dx==0 && dy==0) {
            if(key>=KEY_NUM0 && key<=KEY_NUM9) return;
            int a=getGameAction(key);
            if(a==FIRE) { middle(); return; }
            dx=a==LEFT?-1:a==RIGHT?1:0;
            dy=a==UP?-1:a==DOWN?1:0;
        }
        if(dx==0 && dy==0) return;
        if(side()!=0) {
            int right=dx;
            dx=side()==90?dy:-dy;
            dy=side()==90?-right:right;
        }
        follow=false;
        cx+=back(dx*56,zoom);
        cy+=back(dy*56,zoom);
        wake();
    }

    protected void keyRepeated(int key) {
        int a=key>=KEY_NUM0 && key<=KEY_NUM9 || key==KEY_STAR || key==KEY_POUND?0:getGameAction(key);
        if(a!=FIRE) { if(a!=0 || key==KEY_NUM2 || key==KEY_NUM4 || key==KEY_NUM6 || key==KEY_NUM8) keyPressed(key); }
    }

    void closer(int step) {
        int next=zoom+step;
        if(step>0 && next>top() && next<=DEEP && !online()) {
            if(owner.link==null) say("Näher geht es nur online. Zuerst W995 koppeln."); else owner.offer();
            return;
        }
        if(next<10 || next>top()) { say(step>0?"Näher geht es nicht":"Weiter weg geht es nicht"); return; }
        zoom=next;
        retry=0;
        wake();
    }

    // ---- own position

    /** Middle key: look for the own position, or return to it. Without a server only GPS is left. */
    void locate() {
        if(track==null) { track(owner.link==null); return; }
        if(!fixed) return;
        if(outside()) { say("Du bist außerhalb dieser Karte"); return; }
        follow=true; cx=gx; cy=gy;
        wake();
    }

    /** Own position known and on this map. */
    boolean here() { return fixed && !outside(); }

    boolean tracking() { return track!=null; }

    /** Position comes from the network cell and is only a rough one. */
    boolean rough() { return track instanceof Cell; }

    void untrack() {
        if(track==null) return;
        Object old=track;
        track=null; note=null;
        fixed=follow=arrived=false;
        if(old instanceof Cell) ((Cell)old).stop(); else MapTrack.stop(old);
        repaint();
    }

    void track(boolean gps) {
        untrack();
        noteUntil=Long.MAX_VALUE;
        if(!gps) {
            follow=true;
            note="Suche Standort über Mobilfunk …";
            track=Cell.start(this,owner.link);
            repaint();
            return;
        }
        if(System.getProperty("microedition.location.version")==null) { say("Dieses Gerät bietet Apps kein GPS an."); return; }
        follow=true;
        track=MapTrack.start(this);
        note="GPS sucht Satelliten …";
        repaint();
    }

    void trackFailed(final Object from,final String text) {
        owner.later(new Runnable() { public void run() { if(!closed && track==from) { untrack(); say(text); } } });
    }

    /** The last position stays. The next cell may be known. */
    void cellUnknown(final Object from,final String text) {
        owner.later(new Runnable() { public void run() { if(!closed && track==from) say(text); } });
    }

    void searching(final Object from,final int satellites) {
        owner.later(new Runnable() {
            public void run() {
                if(closed || track!=from) return;
                note=fixed?"GPS-Empfang verloren":satellites<0?"GPS sucht Satelliten …":"GPS sucht, Satelliten: "+satellites;
                noteUntil=Long.MAX_VALUE;
                repaint();
            }
        });
    }

    private boolean outside() {
        if(endless()) return false;
        int reach=area.reach()*5/4;
        return Math.abs(gx-area.x)>reach || Math.abs(gy-area.y)>reach;
    }

    void located(final Object from,final double lat,final double lon,final int metres,final float moving,final float direction) {
        owner.later(new Runnable() {
            public void run() {
                if(closed || track!=from) return;
                gx=worldX(lon); gy=worldY(lat);
                accuracy=metres; speed=moving; course=direction;
                boolean first=!fixed;
                fixed=true;
                if(first || noteUntil==Long.MAX_VALUE) note=null;
                if(outside()) {
                    if(first) say("Du bist "+distance(gx,gy,area.x,area.y)+" von der Kartenmitte entfernt, außerhalb dieser Karte");
                } else if(follow) {
                    cx=gx; cy=gy;
                    int near=metres>300?14:15;
                    if(!arrived && zoom<near) zoom=Math.min(near,top());
                    arrived=true;
                }
                wake(true);
            }
        });
    }

    static int worldX(double lon) { return (int)((lon+180)/360*(1<<24)); }

    static int worldY(double lat) {
        double s=Math.sin(Math.toRadians(lat));
        return (int)((.5-ln((1+s)/(1-s))/(4*Math.PI))*(1<<24));
    }

    /** CLDC has no logarithm. */
    static double ln(double v) {
        int two=0;
        while(v>1.5) { v/=2; two++; }
        while(v<.75) { v*=2; two--; }
        double t=(v-1)/(v+1),square=t*t,sum=0;
        for(int n=1;n<30;n+=2) { sum+=t/n; t*=square; }
        return 2*sum+two*.6931471805599453;
    }

    String distance(int ax,int ay,int bx,int by) {
        double dx=ax-bx,dy=ay-by;
        int metres=(int)(Math.sqrt(dx*dx+dy*dy)*micro()/1000000);
        if(metres<1000) return metres/10*10+" m";
        return metres<20000?metres/1000+","+metres%1000/100+" km":metres/1000+" km";
    }

    // ---- tiles

    private static Long key(int zoom,int x,int y) { return new Long((long)zoom<<40|(long)x<<20|y); }

    /** The missing visible tile closest to the middle, as {zoom, x, y}. */
    private synchronized int[] next() throws InterruptedException {
        while(!closed) {
            int z=zoom,x=at(cx,z),y=at(cy,z),w=wide/2,h=high/2;
            int[] best=null;
            int far=Integer.MAX_VALUE;
            for(int ty=y-h>>8;ty<=y+h>>8;ty++) for(int tx=x-w>>8;tx<=x+w>>8;tx++) {
                if(tiles.containsKey(key(z,tx,ty))) continue;
                int d=Math.abs(tx*TILE+128-x)+Math.abs(ty*TILE+128-y);
                if(d<far) { far=d; best=new int[]{z,tx,ty}; }
            }
            if(best!=null) return best;
            wait();
        }
        return null;
    }

    public void run() {
        try {
            int[] t;
            while((t=next())!=null) {
                Object tile="none";
                try {
                    Image im=MapStore.tile(area,t[0],t[1],t[2]);
                    if(im==null) im=owner.store.kept(hike,t[0],t[1],t[2],online());
                    if(im!=null) tile=im;
                    else if(online()) { tile=rough(t); if(tile==null) tile=NET; }
                } catch(OutOfMemoryError full) {
                    synchronized(this) { tiles.clear(); order.removeAllElements(); room=6; }
                    System.gc();
                    Thread.sleep(200);
                    continue;
                } catch(SecurityException denied) { failed("Lesen der Speicherkarte wurde nicht erlaubt."); }
                catch(Exception broken) { failed("Kartenteil nicht lesbar. Speicherkarte prüfen oder Karte neu laden."); }
                Long key=key(t[0],t[1],t[2]);
                put(key,tile);
            }
        } catch(InterruptedException ignored) {}
    }

    private static final String NET="net";

    /** Only the server has the real tile. */
    private static boolean missing(Object tile) { return tile==NET || tile instanceof Rough; }

    private void put(Long key,Object tile) {
        synchronized(this) {
            if(closed) return;
            if(tiles.put(key,tile)==null) order.addElement(key);
            while(order.size()>room) { tiles.remove(order.elementAt(0)); order.removeElementAt(0); }
            if(missing(tile)) notifyAll();
        }
        repaint();
    }

    /** Up to four visible tiles that only the server has, closest to the middle first. */
    private synchronized Vector wanted() throws InterruptedException {
        while(!closed) {
            long wait=retry-System.currentTimeMillis();
            if(wait>0) { wait(wait); continue; }
            int z=zoom,x=at(cx,z),y=at(cy,z),w=wide/2,h=high/2;
            Vector out=new Vector();
            if(online()) for(int ty=y-h>>8;ty<=y+h>>8;ty++) for(int tx=x-w>>8;tx<=x+w>>8;tx++) {
                if(tx<0 || ty<0 || tx>=1<<z || ty>=1<<z || !missing(tiles.get(key(z,tx,ty)))) continue;
                int d=Math.abs(tx*TILE+128-x)+Math.abs(ty*TILE+128-y),at=out.size();
                while(at>0 && ((int[])out.elementAt(at-1))[3]>d) at--;
                out.insertElementAt(new int[]{z,tx,ty,d},at);
            }
            if(out.size()>0) {
                if(out.size()>4) out.setSize(4);
                return out;
            }
            wait();
        }
        return null;
    }

    private void network() {
        int waited=0;
        try {
            Vector list;
            while((list=wanted())!=null) {
                String problem=null;
                try {
                    String command="map live "+(hike?"W ":"")+((int[])list.elementAt(0))[0];
                    for(int i=0;i<list.size();i++) { int[] t=(int[])list.elementAt(i); command+=" "+t[1]+" "+t[2]; }
                    byte[] data=owner.link.fetch(command);
                    received+=data.length+300;
                    if(data.length==4 && data[0]=='W') {
                        if(++waited<30) { Thread.sleep(700); continue; }
                        problem="Der Server braucht zu lange";
                    } else if(data.length<8 || data[0]!='L' || data[1]!='I' || data[2]!='V' && data[2]!='T')
                        problem=data.length>2 && data[0]=='E'?new String(data,2,data.length-2,"UTF-8"):"Server aktualisieren";
                    else for(int at=3;at<data.length;) {
                        int[] t=(int[])list.elementAt(data[at]);
                        int length=MapStore.number(data,at+1);
                        at+=5;
                        put(key(t[0],t[1],t[2]),Image.createImage(data,at,length));
                        // LIT: some hiking routes may be missing, so ask again another time.
                        if(data[2]=='V') owner.store.keep(hike,t[0],t[1],t[2],data,at,length);
                        at+=length;
                    }
                } catch(InterruptedException stop) { return; }
                catch(OutOfMemoryError full) {
                    synchronized(this) { tiles.clear(); order.removeAllElements(); room=6; notifyAll(); }
                    System.gc();
                    problem="Zu wenig Speicher";
                } catch(SecurityException denied) { problem="Netzzugriff wurde nicht erlaubt"; }
                catch(Exception offline) { problem="Keine Verbindung zum Server"; }
                waited=0;
                if(problem==null) { pause=5000; continue; }
                failed(problem+". Neuer Versuch in "+pause/1000+" s");
                synchronized(this) { retry=System.currentTimeMillis()+pause; }
                pause=Math.min(60000,pause*2);
            }
        } catch(InterruptedException ignored) {}
    }

    private void failed(final String text) {
        owner.later(new Runnable() { public void run() { if(!closed) say(text); } });
    }

    // ---- drawing

    protected void paint(Graphics g) {
        int side=side();
        if(side!=0) try {
            int w=getHeight(),h=getWidth();
            if(sideways==null || sideways.getWidth()!=w || sideways.getHeight()!=h) sideways=Image.createImage(w,h);
            draw(sideways.getGraphics(),w,h);
            g.drawRegion(sideways,0,0,w,h,side==90?Sprite.TRANS_ROT90:Sprite.TRANS_ROT270,0,0,Graphics.TOP|Graphics.LEFT);
            return;
        } catch(OutOfMemoryError full) {
            turned=0;
            sideways=null;
            setFullScreenMode(false);
            say("Zu wenig Speicher für das Querformat");
        }
        draw(g,getWidth(),getHeight());
    }

    void draw(Graphics g,int w,int h) {
        if(w!=wide || h!=high) synchronized(this) { wide=w; high=h; notifyAll(); }
        int x=at(cx,zoom)-w/2,y=at(cy,zoom)-h/2;
        for(int ty=y>>8;ty<=y+h-1>>8;ty++) for(int tx=x>>8;tx<=x+w-1>>8;tx++) {
            Object tile;
            synchronized(this) {
                Long key=key(zoom,tx,ty);
                tile=tiles.get(key);
                // Recently shown tiles stay longest.
                if(tile!=null && order.removeElement(key)) order.addElement(key);
            }
            int left=tx*TILE-x,top=ty*TILE-y;
            if(tile instanceof Image) g.drawImage((Image)tile,left,top,Graphics.TOP|Graphics.LEFT);
            else {
                if(tile instanceof Rough) g.drawImage(((Rough)tile).image,left,top,Graphics.TOP|Graphics.LEFT);
                else { g.setColor(tile==null || tile==NET?LAND:NONE); g.fillRect(left,top,TILE,TILE); }
                if(missing(tile)) {
                    g.setColor(0x505560); g.setFont(small);
                    g.drawString("lädt …",(Math.max(0,left)+Math.min(w,left+TILE))/2,(Math.max(0,top)+Math.min(h,top+TILE)-small.getHeight())/2,Graphics.TOP|Graphics.HCENTER);
                }
            }
        }
        if(pin!=null) marker(g,at(px,zoom)-x,at(py,zoom)-y);
        if(fixed) me(g,at(gx,zoom)-x,at(gy,zoom)-y);
        if(stops==null) scale(g,w,h); else drawStops(g,x,y,w,h);
        String top=note!=null && System.currentTimeMillis()<noteUntil?note:stops!=null?(selected<0?null:shop()==null?stops[selected]:shop().name+" · "+shop().now.text):fixed && follow?rough()?"Ungefähr, ± "+accuracy+" m":"± "+accuracy+" m · "+(int)(speed*3.6f+.5f)+" km/h":pin;
        if(top!=null) banner(g,top,w,h);
    }

    private void marker(Graphics g,int x,int y) {
        g.setColor(0xffffff); g.fillArc(x-9,y-25,18,18,0,360); g.fillTriangle(x-8,y-13,x+8,y-13,x,y+2);
        g.setColor(0xd8232a); g.fillArc(x-7,y-23,14,14,0,360); g.fillTriangle(x-6,y-13,x+6,y-13,x,y);
        g.setColor(0xffffff); g.fillArc(x-3,y-19,6,6,0,360);
    }

    private void me(Graphics g,int x,int y) {
        int r=at((int)(accuracy*1000000L/micro()),zoom);
        g.setColor(0x2f6fe0);
        if(r>9 && r<400) g.drawArc(x-r,y-r,2*r,2*r,0,360);
        if(course>=0 && speed>.8f) {
            double a=Math.toRadians(course),s=Math.sin(a),c=Math.cos(a);
            g.fillTriangle((int)(x+20*s),(int)(y-20*c),(int)(x+8*c),(int)(y+8*s),(int)(x-8*c),(int)(y-8*s));
        }
        g.setColor(0xffffff); g.fillArc(x-8,y-8,16,16,0,360);
        g.setColor(0x2f6fe0); g.fillArc(x-6,y-6,12,12,0,360);
    }

    private void scale(Graphics g,int w,int h) {
        String source="© OpenMapTiles © OpenStreetMap";
        g.setFont(small);
        int line=small.getHeight(),width=small.stringWidth(source)+4;
        g.setColor(0xffffff); g.fillRect(w-width,h-line,width,line);
        g.setColor(0x505050); g.drawString(source,w-2,h-line,Graphics.TOP|Graphics.RIGHT);
        // The longest round distance that fits into 70 pixels.
        long most=(long)back(70,zoom)*micro()/1000000;
        int step=1;
        while(step*10<=most) step*=10;
        int metres=most>=5*step?5*step:most>=2*step?2*step:step;
        int size=at((int)(metres*1000000L/micro()),zoom);
        String text=metres<1000?metres+" m":metres/1000+" km";
        int y=h-line-6;
        g.setColor(0xffffff); g.fillRect(4,y-line-2,Math.max(size,small.stringWidth(text))+6,line+7);
        g.setColor(0x303030);
        g.drawString(text,7,y-line-1,Graphics.TOP|Graphics.LEFT);
        g.fillRect(7,y,size,2); g.fillRect(7,y-3,1,5); g.fillRect(6+size,y-3,1,5);
    }

    private void banner(Graphics g,String text,int w,int h) {
        g.setFont(bold);
        int line=bold.getHeight();
        Vector rows=new Vector();
        while(text.length()>0) {
            int n=text.length();
            if(bold.stringWidth(text)>w-12) {
                while(n>1 && bold.substringWidth(text,0,n)>w-12) n--;
                int space=text.lastIndexOf(' ',n);
                if(space>0) n=space;
            }
            rows.addElement(text.substring(0,n).trim());
            text=text.substring(n).trim();
        }
        int height=rows.size()*line+6,base=0;
        if(selected>=0) base=sy[selected]>cy?small.getHeight()+4:h-small.getHeight()-4-height;
        g.setColor(0x0d1528); g.fillRect(0,base,w,height);
        g.setColor(0xf5f8ff);
        for(int i=0;i<rows.size();i++) g.drawString((String)rows.elementAt(i),w/2,base+3+i*line,Graphics.TOP|Graphics.HCENTER);
    }
}
