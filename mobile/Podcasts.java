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
    private PodcastPanel root,shows,working,playing;
    private volatile PodcastPanel detail;
    private final Command open=new Command("Öffnen",Command.OK,1);
    private volatile PodcastView episodes;
    private int offset,total,target;
    private volatile boolean busy;
    private final Command details=new Command("Details",Command.OK,1);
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
        String[][] options={
            {"","Weiterhören",partial==0?"Nichts angefangen":partial+" angefangen"},
            {"","Downloads",count==0?"Noch keine MP3":count+" offline"},
            {"","Abos","Folgen entdecken"}
        };
        root=new PodcastPanel(this,PodcastPanel.LIBRARY,null,options,partial>0?0:count>0?1:2);
        root.action(open);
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
        String title=section==ALL?"Downloads":section==CONTINUE?"Weiterhören":channels[shows.selection()][1];
        episodes=new PodcastView(this,(cached?"Alt · ":"")+title,rows,section==FEED?offset:0,
                                  section==FEED?total:rows.size(),selection,section==FEED);
        if(section==FEED) episodes.addCommand(refresh);
        episodes.addCommand(details);
        show(episodes);
        loadArt();
    }

    void openTrack() {
        if(rows.size()==0 || busy) return;
        track=(PodcastFiles.Track)rows.elementAt(episodes.selection());
        card();
    }

    void jump(int absolute) {
        if(busy || section!=FEED || absolute<0) return;
        if(absolute>=offset && absolute<offset+rows.size()) {
            episodes.select(absolute-offset);
            loadArt();
        } else requestPage(absolute,false);
    }

    private void requestPage(int absolute,boolean reload) {
        target=absolute;
        task((reload?"pod reload ":"pod page ")+channels[shows.selection()][0]+" "+absolute);
    }

    // One background reader. Only the visible items and the last few covers stay decoded.
    private final Vector pictures=new Vector();
    private volatile PodcastFiles.Track[] wanted=new PodcastFiles.Track[0];
    private boolean reading;
    synchronized void loadArt() {
        if(closed || busy || episodes==null) return;
        PodcastFiles.Track[] view=new PodcastFiles.Track[5];
        for(int i=0;i<view.length;i++) view[i]=episodes.visibleTrack(i);
        loadPictures(view);
    }

    synchronized void loadPictures(PodcastFiles.Track[] view) {
        if(closed || busy) return;
        wanted=view;
        if(reading) return;
        reading=true;
        new Thread(new Runnable() {
            public void run() { readPictures(); }
        }).start();
    }

    private synchronized void remember(PodcastFiles.Track t,Image im) {
        pictures.removeElement(t);
        pictures.addElement(t);
        t.image=im;
        if(pictures.size()>7) {
            PodcastFiles.Track old=(PodcastFiles.Track)pictures.elementAt(0);
            old.image=null; old.tried=false;
            pictures.removeElementAt(0);
        }
    }

    private void readPictures() {
        while(true) {
            PodcastFiles.Track[] view=wanted;
            boolean again=false;
            for(int i=0;i<view.length && view[i]!=null && !closed && wanted==view;i++) {
                PodcastFiles.Track t=view[i];
                if(t.tried || t.image!=null) continue;
                try {
                    byte[] data=PodcastFiles.cover(t,null);
                    boolean show=t.showTag!=null;
                    if(data==null && (show || section==FEED) && link!=null && !busy && wanted==view) {
                        data=show?link.showCover(t.id):link.cover(t.id);
                        if(data.length==4 && data[0]=='W') { again=true; continue; }
                        if(data.length>4) PodcastFiles.cover(t,data);
                    }
                    if(data!=null && data.length>4) {
                        remember(t,Image.createImage(data,0,data.length));
                        if(show) {
                            PodcastPanel menu=shows;
                            if(menu!=null) menu.repaint();
                            continue;
                        }
                        PodcastView screen=episodes;
                        if(screen!=null) screen.repaint();
                        PodcastPanel card=detail;
                        if(card!=null) card.repaint();
                    } else if(data!=null) t.tried=true;
                } catch(Exception ignored) { t.tried=true; }
            }
            synchronized(this) {
                if(closed || busy || (wanted==view && !again)) { reading=false; return; }
            }
            try { Thread.sleep(550); } catch(InterruptedException ignored) {}
        }
    }

    private void card() {
        detail=new PodcastPanel(this,PodcastPanel.DETAIL,track,null,0);
        detail.failed=saveFailed;
        if(track.url.length()==0) {
            detail.action(download);
        } else {
            detail.action(track.seconds>0?resume:start);
            if(track.seconds>0) detail.addCommand(fromStart);
            detail.addCommand(remove);
        }
        detail.addCommand(track.seconds<0?reset:heard);
        show(detail);
    }

    private void leaveCard() {
        int i=episodes.selection();
        if(section==FEED) list(i,false);
        else {
            local(section);
            if(episodes!=null) { episodes.select(i); loadArt(); }
        }
    }

    public void commandAction(Command c,Displayable d) {
        if(c==cancel) { cancelled=true; working.note="Abbruch …"; working.repaint(); return; }
        if(c==back) {
            if(d==root) {
                shutdown();
                if(home instanceof HomeScreen && ((HomeScreen)home).preview!=0)
                    ((HomeScreen)home).podcast(files.recent());
                display.setCurrent(home);
            }
            else if(d==shows) { wanted=new PodcastFiles.Track[0]; menu(); }
            else if(d==episodes) { wanted=new PodcastFiles.Track[0]; if(section==FEED) { show(shows); shows.loadShows(); } else menu(); }
            else if(d==detail) leaveCard();
            else { stop(); card(); }
            return;
        }
        if(c==details && d==episodes) { openTrack(); return; }
        if(c==open) {
            if(d==root) {
                int i=root.selection();
                if(i==2) task("pod"); else local(i==0?CONTINUE:ALL);
            } else if(d==shows) {
                section=FEED;
                requestPage(0,false);
            }
        } else if(c==refresh) requestPage(0,true);
        else if(c==download) task("download");
        else if(c==remove) {
            PodcastPanel ask=new PodcastPanel(this,PodcastPanel.DELETE,track,null,0);
            ask.action(confirm); show(ask);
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
        busy=true;
        wanted=new PodcastFiles.Track[0];
        action=what;
        cancelled=false;
        boolean downloading=what.equals("download");
        working=new PodcastPanel(this,downloading?PodcastPanel.DOWNLOAD:PodcastPanel.WAIT,downloading?track:null,null,0);
        working.note=downloading?"WLAN und MP3 prüfen …":what.startsWith("pod")?"Abos synchronisieren …":"Bitte warten …";
        if(downloading) {
            percent=-1;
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
        final String text=offset/1048576+" / "+total/1048576+" MB";
        display.callSerially(new Runnable() {
            public void run() { if(!closed && !cancelled) { working.note=text; working.update(value,100); } }
        });
    }

    public void run() {
        String result="",failure=null;
        try {
            if(action.equals("download")) {
                files.download(track,link,new PhotoSync(display,home,link),this);
                if(!cancelled && track.url.length()>0) {
                    try {
                        byte[] art=link.cover(track.id);
                        if(art.length>4) {
                            PodcastFiles.cover(track,art);
                            if(track.image==null) remember(track,Image.createImage(art,0,art.length));
                        }
                    } catch(Exception optional) {}
                }
            }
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
                busy=false;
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
        for(int i=0;i<channels.length;i++) channels[i]=PhonePlanner.split(lines[i+1],'\t');
        shows=new PodcastPanel(this,PodcastPanel.SHOWS,null,channels,0);
        shows.action(open);
        show(shows);
        shows.loadShows();
    }

    private void feed(String data) throws Exception {
        String[] lines=PhonePlanner.split(data,'\n');
        String[] header=PhonePlanner.split(lines[0],'\t');
        if(header.length<3 || lines.length<2) throw new IOException();
        offset=Integer.parseInt(header[1]); total=Integer.parseInt(header[2]);
        rows.removeAllElements();
        for(int i=1;i<lines.length;i++) {
            String[] parts=PhonePlanner.split(lines[i],'\t');
            PodcastFiles.Track t=files.find(parts[0]);
            if(t==null) t=new PodcastFiles.Track();
            t.id=parts[0]; t.show=channels[shows.selection()][1]; t.title=parts[1]; t.date=parts[2];
            int value=Integer.parseInt(parts[3]);
            if(t.seconds!=value) {
                t.seconds=value;
                if(t.record!=0) files.save(t);
            }
            rows.addElement(t);
        }
        list(Math.min(lines.length-2,Math.max(0,target-offset)),data.startsWith("C"));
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
        playing.active=active;
        playing.action(active?pause:resume);
        playing.update((int)(player.getMediaTime()/1000000L),(int)(player.getDuration()/1000000L));
    }

    private void play() throws Exception {
        playing=new PodcastPanel(this,PodcastPanel.PLAYER,track,null,0);
        final Player p=player;
        p.addPlayerListener(this);
        p.start();
        files.markRecent(track);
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
                            playing.update(now,(int)(end/1000000L));
                            if(Math.abs(now-track.seconds)>=15) bookmark(now);
                        }
                    });
                    try { Thread.sleep(1000); } catch(InterruptedException e) { return; }
                }
            }
        }).start();
    }

    void skip(PodcastPanel screen,int seconds) {
        Player p=player;
        if(p==null || playing!=screen || closed) return;
        try {
            long now=p.getMediaTime(),duration=p.getDuration();
            if(now<0) throw new IOException();
            long target=Math.max(0L,now+seconds*1000000L);
            if(duration>0) target=Math.min(duration,target);
            // The MP3 decoder can round the requested time to a frame boundary.
            long actual=p.setMediaTime(target);
            if(actual<0) throw new IOException();
            int position=(int)(actual/1000000L);
            screen.update(position,(int)(duration/1000000L));
            bookmark(position);
        } catch(Exception e) {
            if(player==p && !closed) error("Springen nicht möglich.",screen);
        }
    }

    private void checkpoint(Player p) {
        long time=p.getMediaTime();
        if(time>=0) bookmark((int)(time/1000000L));
    }

    private void bookmark(int seconds) {
        track.seconds=seconds; track.dirty=true;
        try { files.save(track); saveFailed=false; }
        catch(Exception ex) { saveFailed=true; }
        if(playing!=null) { playing.failed=saveFailed; playing.repaint(); }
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
