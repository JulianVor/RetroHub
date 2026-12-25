import java.io.*;
import java.util.Vector;
import javax.microedition.lcdui.*;
import javax.microedition.media.*;

/** Local library first. Only subscriptions and explicit downloads need a connection. */
final class Podcasts implements CommandListener, PlayerListener, Runnable {
    private final Display display;
    private final Displayable home;
    private final DeviceLink link;
    private final PodcastFiles files;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command refresh=new Command("Neu laden",Command.SCREEN,1);
    private final Command start=new Command("Abspielen",Command.OK,1);
    private final Command resume=new Command("Weiter",Command.OK,1);
    private final Command fromStart=new Command("Von vorne",Command.SCREEN,1);
    private final Command download=new Command("Laden",Command.OK,1);
    private final Command heard=new Command("Gehört",Command.SCREEN,2);
    private final Command reset=new Command("Offen",Command.SCREEN,2);
    private final Command remove=new Command("MP3 löschen",Command.SCREEN,3);
    private final Command confirm=new Command("Löschen",Command.OK,1);
    private final Command cancel=new Command("Abbrechen",Command.CANCEL,1);
    private final Command pause=new Command("Pause",Command.OK,1);
    private List root,shows,episodes;
    private Form detail,working,playing;
    private Gauge gauge;
    private StringItem timing;
    private String[][] channels;
    private final Vector rows=new Vector();
    private PodcastFiles.Track track;
    private String action;
    private int section,percent=-1;
    private volatile Player player;
    volatile boolean cancelled;
    private volatile boolean closed,saveFailed;
    private static final int ALL=1,CONTINUE=2,FEED=3;

    Podcasts(Display display,Displayable home,DeviceLink link,String host) {
        this.display=display; this.home=home; this.link=link;
        files=new PodcastFiles(host);
    }

    static Image icon() {
        Image im=Image.createImage(24,24);
        Graphics g=im.getGraphics();
        g.setColor(0x743ac2); g.fillRect(0,0,24,24);
        g.setColor(0xffffff);
        g.drawArc(3,2,17,17,-42,264); g.drawArc(6,5,11,11,-32,244);
        g.fillArc(9,8,6,6,0,360); g.fillRoundRect(10,15,4,7,3,3);
        return im;
    }

    private void show(Displayable d) {
        d.addCommand(back);
        d.setCommandListener(this);
        display.setCurrent(d);
    }

    private void error(String text,Displayable dest) {
        Alert a=new Alert("Podcasts",text,null,AlertType.INFO);
        a.setTimeout(Alert.FOREVER);
        display.setCurrent(a,dest);
    }

    void begin() {
        try { files.load(); menu(); }
        catch(Exception ex) { error("Hörstand nicht lesbar.",home); }
    }

    private void menu() {
        int count=0,partial=0;
        for(int i=0;i<files.tracks.size();i++) {
            PodcastFiles.Track t=(PodcastFiles.Track)files.tracks.elementAt(i);
            if(t.url.length()>0) { count++; if(t.seconds>0) partial++; }
        }
        root=new List("Podcasts",List.IMPLICIT);
        root.append("Weiterhören ("+partial+")",null);
        root.append("Downloads ("+count+")",null);
        root.append("Abos",null);
        root.setSelectedIndex(partial>0?0:count>0?1:2,true);
        shows=null; episodes=null; detail=null;
        rows.removeAllElements();
        show(root);
    }

    private void local(int type) {
        section=type;
        rows.removeAllElements();
        for(int i=0;i<files.tracks.size();i++) {
            PodcastFiles.Track t=(PodcastFiles.Track)files.tracks.elementAt(i);
            if(t.url.length()>0 && (type==ALL || t.seconds>0)) rows.addElement(t);
        }
        if(rows.size()==0) {
            menu();
            error(type==ALL?"Unter Abos eine Folge laden.":"Keine angefangene Folge.",root);
        } else list(0,false);
    }

    private void list(int selection,boolean cached) {
        String title=section==ALL?"Downloads":section==CONTINUE?"Weiterhören":channels[shows.getSelectedIndex()][1];
        episodes=new List((cached?"Gespeichert · ":"")+title,List.IMPLICIT);
        episodes.setFitPolicy(Choice.TEXT_WRAP_ON);
        for(int i=0;i<rows.size();i++) {
            PodcastFiles.Track t=(PodcastFiles.Track)rows.elementAt(i);
            String label=section==FEED?t.date:t.show;
            episodes.append(t.title+"\n"+label+" · "+t.status()+(section==FEED && t.url.length()>0?" · Offline":""),null);
        }
        if(section==FEED) episodes.addCommand(refresh);
        if(rows.size()>0) episodes.setSelectedIndex(Math.min(selection,rows.size()-1),true);
        show(episodes);
    }

    private void card() {
        detail=new Form(track.show);
        if(saveFailed) detail.append("Hörstand nicht gespeichert. Speicher prüfen.\n");
        detail.append(track.title+"\n"+track.date+"\n\n"+track.status());
        if(track.url.length()==0) {
            detail.append("\n\nMP3 über WLAN laden.");
            detail.addCommand(download);
        } else {
            detail.append("\nOffline verfügbar");
            detail.addCommand(track.seconds>0?resume:start);
            if(track.seconds>0) detail.addCommand(fromStart);
            detail.addCommand(remove);
        }
        detail.addCommand(track.seconds<0?reset:heard);
        show(detail);
    }

    private void leaveCard() {
        int i=episodes.getSelectedIndex();
        if(section==FEED) list(i,false);
        else {
            local(section);
            if(episodes!=null && episodes.size()>0) episodes.setSelectedIndex(Math.min(i,episodes.size()-1),true);
        }
    }

    public void commandAction(Command c,Displayable d) {
        if(c==cancel) { cancelled=true; working.setTitle("Abbruch …"); return; }
        if(c==back) {
            if(d==root) { shutdown(); display.setCurrent(home); }
            else if(d==shows) menu();
            else if(d==episodes) { if(section==FEED) show(shows); else menu(); }
            else if(d==detail) leaveCard();
            else { stop(); card(); }
            return;
        }
        if(c==List.SELECT_COMMAND) {
            if(d==root) {
                int i=root.getSelectedIndex();
                if(i==2) task("pod"); else local(i==0?CONTINUE:ALL);
            } else if(d==shows) {
                section=FEED;
                task("pod list "+channels[shows.getSelectedIndex()][0]);
            } else if(d==episodes && rows.size()>0) {
                track=(PodcastFiles.Track)rows.elementAt(episodes.getSelectedIndex());
                card();
            }
        } else if(c==refresh) task("pod refresh "+channels[shows.getSelectedIndex()][0]);
        else if(c==download) task("download");
        else if(c==remove) {
            Form ask=new Form("MP3 löschen?");
            ask.append(track.title+"\n\nDie Datei wird auch aus dem Musikplayer entfernt. Der Hörstand bleibt.");
            ask.addCommand(confirm); show(ask);
        } else if(c==confirm) task("remove");
        else if(c==heard || c==reset) { bookmark(c==heard?-1:0); card(); }
        else if(c==pause) pause();
        else if(c==resume && d==playing) {
            try { player.start(); controls(true); }
            catch(Exception e) { stop(); card(); error("Wiedergabe nicht möglich.",detail); }
        } else if(c==start || c==resume || c==fromStart) task(c==resume?"continue":"play");
    }

    private void task(String what) {
        if(link==null && what.startsWith("pod")) { error("Zuerst W995 koppeln.",root); return; }
        action=what;
        cancelled=false;
        working=new Form("Podcasts");
        working.append(what.equals("download")?"WLAN und MP3 prüfen …":what.startsWith("pod")?"Abos und Hörstand laden …":"Bitte warten …");
        if(what.equals("download")) {
            percent=-1;
            gauge=new Gauge(null,false,100,0);
            working.append(gauge);
            working.addCommand(cancel);
        }
        working.setCommandListener(this);
        display.setCurrent(working);
        new Thread(this).start();
    }

    void progress(int offset,int total) {
        final int value=(int)(100L*offset/total);
        if(value==percent) return;
        percent=value;
        final String text=value+" % · "+offset/1048576+" / "+total/1048576+" MB";
        display.callSerially(new Runnable() {
            public void run() { if(!closed && !cancelled) { gauge.setValue(value); working.setTitle(text); } }
        });
    }

    public void run() {
        String result="",failure=null;
        try {
            if(action.equals("download")) files.download(track,link,new PhotoSync(display,home,link),this);
            else if(action.equals("remove")) files.remove(track);
            else if(action.equals("play") || action.equals("continue")) prepare(action.equals("continue")?track.seconds:0);
            else {
                files.flush(link);
                result=link.send(action);
                if(result.startsWith("E") || result.length()==0) throw new IOException("Abos nicht verfügbar.");
            }
        } catch(SecurityException e) { failure="Netz- und Dateizugriff erlauben."; }
        catch(Exception e) { failure=e instanceof IOException && e.getMessage()!=null?e.getMessage():"Vorgang fehlgeschlagen. Verbindung und Datei prüfen."; }
        final String reply=result,problem=failure;
        display.callSerially(new Runnable() {
            public void run() {
                if(closed) { stop(); return; }
                Displayable dest=action.equals("pod")?root:action.startsWith("pod ")?(Displayable)shows:detail;
                try {
                    if(problem!=null) { error(problem,dest); return; }
                    if(action.equals("pod")) subscriptions(reply);
                    else if(action.startsWith("pod ")) feed(reply);
                    else if(action.equals("remove")) leaveCard();
                    else if(action.equals("download")) card();
                    else play();
                } catch(Exception e) { stop(); error("Daten oder MP3 nicht lesbar.",dest); }
            }
        });
    }

    private void subscriptions(String data) {
        String[] lines=PhonePlanner.split(data,'\n');
        if(lines.length==1) { error("Im Dashboard unter Podcasts abonnieren.",root); return; }
        channels=new String[lines.length-1][];
        shows=new List("Abos",List.IMPLICIT);
        for(int i=0;i<channels.length;i++) {
            channels[i]=PhonePlanner.split(lines[i+1],'\t');
            shows.append(channels[i][1]+" · "+channels[i][2]+" offen",null);
        }
        show(shows);
    }

    private void feed(String data) throws Exception {
        String[] lines=PhonePlanner.split(data,'\n');
        rows.removeAllElements();
        for(int i=1;i<lines.length;i++) {
            String[] parts=PhonePlanner.split(lines[i],'\t');
            PodcastFiles.Track t=files.find(parts[0]);
            if(t==null) t=new PodcastFiles.Track();
            t.id=parts[0]; t.show=channels[shows.getSelectedIndex()][1]; t.title=parts[1]; t.date=parts[2];
            int value=Integer.parseInt(parts[3]);
            if(t.seconds!=value) {
                t.seconds=value;
                if(t.record!=0) files.save(t);
            }
            rows.addElement(t);
        }
        list(0,data.startsWith("C"));
    }

    static void seek(Player p,int seconds) throws Exception {
        if(seconds<=0) return;
        long actual=p.setMediaTime(seconds*1000000L);
        if(actual<=0 || Math.abs(actual-seconds*1000000L)>3000000L)
            throw new IOException("Springen zu "+PodcastFiles.clock(seconds)+" nicht möglich.");
    }

    private void prepare(int seconds) throws Exception {
        Player p=Manager.createPlayer(track.url);
        try {
            p.realize(); p.prefetch();
            seek(p,seconds);
            if(closed) { p.close(); return; }
            player=p;
        } catch(Exception e) { p.close(); throw e; }
    }

    private void controls(boolean active) {
        playing.removeCommand(active?resume:pause);
        playing.addCommand(active?pause:resume);
        playing.setTitle(active?"Wiedergabe":"Pausiert");
    }

    private void play() throws Exception {
        playing=new Form("Wiedergabe");
        playing.append(track.show+"\n"+track.title+"\n");
        timing=new StringItem(null,"");
        playing.append(timing);
        final Player p=player;
        p.addPlayerListener(this);
        p.start();
        controls(true);
        show(playing);
        new Thread(new Runnable() {
            public void run() {
                while(player==p) {
                    display.callSerially(new Runnable() {
                        public void run() {
                            if(player!=p || p.getState()!=Player.STARTED) return;
                            int now=(int)(p.getMediaTime()/1000000L);
                            long end=p.getDuration();
                            timing.setText(PodcastFiles.clock(now)+(end>0?" / "+PodcastFiles.clock((int)(end/1000000L)):""));
                            if(Math.abs(now-track.seconds)>=15) bookmark(now);
                        }
                    });
                    try { Thread.sleep(1000); } catch(InterruptedException e) { return; }
                }
            }
        }).start();
    }

    private void checkpoint(Player p) {
        long time=p.getMediaTime();
        if(time>=0) bookmark((int)(time/1000000L));
    }

    private void bookmark(int seconds) {
        track.seconds=seconds; track.dirty=true;
        try { files.save(track); saveFailed=false; }
        catch(Exception ex) { saveFailed=true; if(timing!=null) timing.setText("Hörstand nicht gespeichert."); }
    }

    void pause() {
        Player p=player;
        if(p==null || playing==null || p.getState()!=Player.STARTED) return;
        try { checkpoint(p); p.stop(); controls(false); }
        catch(Exception e) { stop(); }
    }

    private void stop() {
        Player p=player;
        player=null;
        if(p!=null) {
            if(p.getState()==Player.STARTED) checkpoint(p);
            p.close();
        }
        playing=null;
    }

    public void playerUpdate(final Player p,final String event,Object data) {
        if(PlayerListener.DEVICE_UNAVAILABLE.equals(event) || PlayerListener.STOPPED.equals(event)) {
            display.callSerially(new Runnable() {
                public void run() {
                    if(player==p && playing!=null && p.getState()!=Player.STARTED && p.getState()!=Player.CLOSED) {
                        checkpoint(p);
                        controls(false);
                    }
                }
            });
        }
        if(PlayerListener.END_OF_MEDIA.equals(event) || PlayerListener.ERROR.equals(event))
            display.callSerially(new Runnable() {
                public void run() {
                    if(p!=player) return;
                    boolean finished=PlayerListener.END_OF_MEDIA.equals(event);
                    stop();
                    if(finished) bookmark(-1);
                    card();
                    if(!finished) error("Fehler beim Abspielen.",detail);
                }
            });
    }

    void shutdown() { closed=true; cancelled=true; stop(); }
}
