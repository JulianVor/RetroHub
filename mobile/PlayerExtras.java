import java.io.*;
import java.util.Vector;
import javax.microedition.lcdui.*;
import javax.microedition.media.*;
import javax.microedition.media.control.VolumeControl;
import javax.microedition.rms.RecordStore;

/** What makes the podcast player behave like the Walkman: media keys, their light, the headset. */
final class PlayerExtras implements CommandListener {
    private static final String STORE="rh-player";
    /** From the profiles of Sony Ericsson's SDK. The keys for back and forward are not in there. */
    private static final int WALKMAN=-22,PLAY=-23;
    private static final int BACK=1,FORWARD=2,TOGGLE=3,NOTHING=4;
    private final Podcasts owner;
    private final Display display;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private String address="",name="";
    /** Pairs of key code and meaning. */
    private int[] keys=new int[0];
    private int light=1;
    private boolean active;
    private Object watch,plug;
    private boolean listed;
    private List options,ask,devices;
    private Vector paired;
    private Displayable from;
    private int unknown;
    private Test test;
    private final Vector lines=new Vector();

    PlayerExtras(Podcasts owner,Display display) {
        this.owner=owner; this.display=display;
        try {
            RecordStore db=RecordStore.openRecordStore(STORE,true);
            try {
                if(db.getNumRecords()>0) {
                    DataInputStream in=new DataInputStream(new ByteArrayInputStream(db.getRecord(1)));
                    address=in.readUTF(); name=in.readUTF(); light=in.readInt();
                    int[] stored=new int[in.readInt()];
                    for(int i=0;i<stored.length;i++) stored[i]=in.readInt();
                    keys=stored;
                }
            } finally { db.closeRecordStore(); }
        } catch(Exception fresh) {}
    }

    private void save() {
        try {
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(buf);
            out.writeUTF(address); out.writeUTF(name); out.writeInt(light); out.writeInt(keys.length);
            for(int i=0;i<keys.length;i++) out.writeInt(keys[i]);
            byte[] data=buf.toByteArray();
            RecordStore db=RecordStore.openRecordStore(STORE,true);
            try { if(db.getNumRecords()==0) db.addRecord(data,0,data.length); else db.setRecord(1,data,0,data.length); }
            finally { db.closeRecordStore(); }
        } catch(Exception full) { log("Nicht gespeichert"); }
    }

    // ---- keys

    private int meaning(int code) {
        for(int i=0;i<keys.length;i+=2) if(keys[i]==code) return keys[i+1];
        return code==PLAY?TOGGLE:0;
    }

    /** Digits, navigation, softkeys, C, calls, camera, browser, Walkman and volume have their own purpose. */
    private static boolean reserved(int code) {
        return code>=-12 || code<=WALKMAN+2 && code>=WALKMAN || code<=-24 && code>=-26 || code==-36 || code==-37;
    }

    /** True if this was a media key. */
    boolean key(PodcastPanel screen,boolean player,int code) {
        int what=meaning(code);
        if(what==TOGGLE) { owner.toggle(screen); return true; }
        if(!player) return false;
        if(what==BACK || what==FORWARD) { owner.skip(screen,what==BACK?-10:10); return true; }
        if(what==NOTHING) return true;
        if(reserved(code)) return false;
        unknown=code;
        ask=new List("Neue Taste. Was soll sie tun?",List.IMPLICIT);
        ask.append("10 Sekunden zurück",null);
        ask.append("10 Sekunden vor",null);
        ask.append("Wiedergabe / Pause",null);
        ask.append("Nichts",null);
        from=screen;
        open(ask);
        return true;
    }

    private void learn(int code,int what) {
        int[] more=new int[keys.length+2];
        System.arraycopy(keys,0,more,0,keys.length);
        more[keys.length]=code; more[keys.length+1]=what;
        keys=more;
        save();
    }

    // ---- light and headset

    /** Every start, pause and end of the playback. */
    void playing(boolean now) {
        if(now==active) return;
        active=now;
        log(now?"Wiedergabe":"Pause");
        try { Lights.set(light,now?100:0); } catch(Throwable missing) {}
        watch(now);
        plug();
    }

    /** Headphones with a cable. The device test shows them without playback too. */
    private void plug() {
        boolean on=active || test!=null;
        if(on==(plug!=null)) return;
        try {
            if(on) plug=Presence.watch(this);
            else { Object old=plug; plug=null; Presence.stop(old); }
        } catch(Throwable missing) { plug=null; }
    }

    void unplugged(final Object who) {
        display.callSerially(new Runnable() { public void run() { if(active && plug==who) owner.pause(); } });
    }

    private void watch(boolean on) {
        try {
            if(watch!=null) Headset.stop(watch);
            watch=on && address.length()>0?Headset.watch(this,address):null;
        } catch(Throwable missing) { watch=null; }
    }

    void lost(final Object who) {
        display.callSerially(new Runnable() { public void run() { if(watch==who) owner.pause(); } });
    }

    // ---- screens

    private void open(Displayable d) {
        d.addCommand(back);
        d.setCommandListener(this);
        display.setCurrent(d);
    }

    private void alert(String text,Displayable next) {
        Alert a=new Alert("Wiedergabe",text,null,AlertType.INFO);
        a.setTimeout(Alert.FOREVER);
        display.setCurrent(a,next);
    }

    void options(Displayable parent) {
        from=parent;
        options=new List("Wiedergabe",List.IMPLICIT);
        options.append("Headset: "+(address.length()==0?"keins":name),null);
        options.append("Medientasten neu anlernen",null);
        options.append("Gerätetest",null);
        open(options);
    }

    public void commandAction(Command c,Displayable d) {
        if(c==back) {
            if(d==test || d==devices) { test=null; plug(); options(from); }
            else display.setCurrent(from);
            return;
        }
        if(d==ask) {
            learn(unknown,ask.getSelectedIndex()+1);
            display.setCurrent(from);
        } else if(d==devices) {
            int i=devices.getSelectedIndex();
            address=i==0?"":((String[])paired.elementAt(i-1))[0];
            name=i==0?"":((String[])paired.elementAt(i-1))[1];
            save();
            watch(active);
            options(from);
        } else if(d==options) {
            int i=options.getSelectedIndex();
            if(i==0) new Thread(new Runnable() { public void run() { search(); } }).start();
            else if(i==1) {
                keys=new int[0];
                save();
                alert("Bei laufender Wiedergabe eine Taste drücken. Meldet das Handy sie an die App, fragt die App, was sie tun soll. Vor und Zurück an der Seite des W995 meldet es nicht.",from);
            } else { test=new Test(); plug(); open(test); }
        }
    }

    private void search() {
        String problem=null;
        try {
            paired=Headset.paired();
            if(paired==null) problem="Bluetooth ist aus. Bitte am Handy einschalten.";
            else if(paired.size()==0) problem="Kein gekoppeltes Bluetooth-Gerät gefunden.";
        } catch(Throwable missing) { problem="Bluetooth ist für Java-Apps nicht erreichbar."; }
        final String text=problem;
        display.callSerially(new Runnable() {
            public void run() {
                if(display.getCurrent()!=options) return;
                if(text!=null) { alert(text,options); return; }
                devices=new List("Dein Headset",List.IMPLICIT);
                devices.append("Keins",null);
                for(int i=0;i<paired.size();i++) devices.append(((String[])paired.elementAt(i))[1],null);
                open(devices);
            }
        });
    }

    // ---- device test

    void log(String text) {
        synchronized(lines) {
            lines.insertElementAt(text,0);
            if(lines.size()>30) lines.removeElementAt(30);
        }
        Test shown=test;
        if(shown!=null) shown.repaint();
    }

    /** Shows what the phone reveals about keys, lights and accessories. */
    private final class Test extends Canvas implements Runnable {
        private final Font font=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
        private int chosen,pressed;

        /** Some keys only show up when released. */
        protected void keyReleased(int key) { if(key!=pressed) log("Losgelassen "+key); pressed=0; }

        protected void showNotify() { new Thread(this).start(); }

        public void run() {
            String before="",sensors="";
            while(test==this && isShown()) {
                String now="";
                try { sensors=Probe.sensors(); } catch(Throwable missing) { sensors="keine"; }
                Player p=owner.player();
                if(p!=null) try {
                    VolumeControl v=(VolumeControl)p.getControl("VolumeControl");
                    now="Player "+p.getState()+(v==null?"":", Pegel "+v.getLevel()+(v.isMuted()?" stumm":""));
                } catch(Throwable closing) {}
                String all=sensors+"|"+now;
                if(!all.equals(before)) {
                    if(!listed) { listed=true; log("Sensoren: "+sensors); }
                    if(now.length()>0) log(now);
                    before=all;
                }
                try { Thread.sleep(1000); } catch(InterruptedException end) { return; }
            }
        }

        protected void keyPressed(int key) {
            pressed=key;
            if(key>=KEY_NUM0 && key<=KEY_NUM9) {
                String problem;
                chosen=key-KEY_NUM0;
                try { problem=Lights.set(chosen,100); } catch(Throwable missing) { problem="nicht unterstützt"; }
                log("Licht "+chosen+": "+(problem==null?"an?":problem));
            } else if(key==KEY_STAR) {
                try { for(int i=1;i<10;i++) Lights.set(i,0); } catch(Throwable missing) {}
                log("Lichter aus");
            } else if(key==KEY_POUND) {
                // Light 0 is the screen. It must not go out with the music.
                if(chosen>0) { light=chosen; save(); log("Licht "+light+" gemerkt"); }
            } else {
                String text="";
                try { text=getKeyName(key); } catch(Throwable unnamed) {}
                log("Taste "+key+" "+text);
            }
        }

        protected void paint(Graphics g) {
            int w=getWidth(),h=getHeight(),row=font.getHeight(),y=4+2*row;
            g.setColor(0x101324); g.fillRect(0,0,w,h);
            g.setFont(font); g.setColor(0xc0adff);
            g.drawString("1-9 Licht, # merken, * aus",4,2,0);
            g.drawString("Andere Tasten: Code",4,2+row,0);
            g.setColor(0xf6f6ff);
            synchronized(lines) {
                for(int i=0;i<lines.size() && y<h;i++) {
                    String s=(String)lines.elementAt(i);
                    while(s.length()>0 && y<h) {
                        int n=s.length();
                        while(n>1 && font.substringWidth(s,0,n)>w-8) n--;
                        g.drawString(s.substring(0,n),4,y,0);
                        s=s.substring(n); y+=row;
                    }
                }
            }
        }
    }
}
