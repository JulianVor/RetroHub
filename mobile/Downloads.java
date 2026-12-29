import java.io.IOException;
import java.util.Vector;
import javax.microedition.lcdui.*;

/** One worker per MIDlet. Never create a second DeviceLink for a download. */
final class Downloads implements Runnable {
    private final Vector queue=new Vector(),history=new Vector();
    private volatile Panel panel;
    private volatile Display display;
    private boolean running;
    private volatile boolean stopping;
    private int done,failed,aborted;

    static final class Job {
        final String title;
        final boolean podcast;
        volatile String status="Wartet";
        volatile int percent;
        volatile boolean cancelled,finished,saved;
        private Downloads owner;
        private DeviceLink link;
        private PodcastFiles files;
        private PodcastFiles.Track track;
        private MapStore store;
        private MapStore.Area area;

        Job(MapStore store,MapStore.Area area,DeviceLink link) {
            this.store=store; this.area=area; this.link=link;
            title=area.name; podcast=false;
        }

        Job(PodcastFiles files,PodcastFiles.Track track,DeviceLink link) {
            this.files=files; this.track=track; this.link=link;
            title=track.title; podcast=true;
        }

        void note(String text) {
            status=text;
            if(owner!=null) owner.update();
        }

        void progress(int bytes,int total) {
            int p=(int)(100L*bytes/Math.max(1,total));
            if(p==percent) return;
            percent=p;
            note(p+"%   "+MapStore.size(bytes)+" / "+MapStore.size(total));
        }

        void transfer() throws Exception {
            if(podcast) {
                files.download(track,link,this);
                saved=track.url.length()>0;
                if(!cancelled && track.url.length()>0) try {
                    byte[] art=link.cover(track.id);
                    if(art.length>4) PodcastFiles.cover(track,art);
                } catch(Exception optional) {}
            } else {
                store.download(area,link,this);
                saved=area.version.length()>0 && !cancelled;
            }
        }

        void release() {
            finished=true;
            link=null; track=null; files=null; store=null; area=null; owner=null;
        }
    }

    private Job job(int i) { return (Job)queue.elementAt(i); }
    synchronized int pending() { return queue.size(); }

    // Reopening a library during a transfer must see the same RMS records.
    synchronized MapStore maps() {
        for(int i=0;i<queue.size();i++) if(!job(i).podcast) return job(i).store;
        return null;
    }

    synchronized PodcastFiles library(String host) {
        for(int i=0;i<queue.size();i++) {
            PodcastFiles f=job(i).files;
            if(f!=null && host.equals(f.host)) return f;
        }
        return null;
    }

    synchronized PodcastFiles.Track track(PodcastFiles files,String id) {
        for(int i=0;i<queue.size();i++) {
            Job j=job(i);
            if(j.files==files && id.equals(j.track.id)) return j.track;
        }
        return files.find(id);
    }

    synchronized boolean contains(MapStore.Area area) {
        for(int i=0;i<queue.size();i++) if(job(i).area==area) return true;
        return false;
    }

    synchronized boolean add(Display d,Job next) {
        if(next.link==null) return false;
        for(int i=0;i<queue.size();i++) {
            Job j=job(i);
            if(j.podcast==next.podcast && (j.podcast?j.track.id.equals(next.track.id):j.area.id.equals(next.area.id))) return false;
        }
        display=d;
        next.owner=this;
        queue.addElement(next);
        if(!running) {
            running=true;
            done=failed=aborted=0;
            new Thread(this).start();
        }
        return true;
    }

    synchronized void stop(DeviceLink link) {
        for(int i=0;i<queue.size();i++) if(job(i).link==link) job(i).cancelled=true;
    }

    synchronized void shutdown() {
        stopping=true;
        for(int i=0;i<queue.size();i++) job(i).cancelled=true;
    }

    private void update() {
        Panel p=panel;
        if(p!=null) p.repaint();
    }

    public void run() {
        for(;;) {
            Job j;
            synchronized(this) { j=job(0); }
            String problem=null;
            try {
                if(!j.cancelled) {
                    j.note("Startet …");
                    j.transfer();
                }
            } catch(SecurityException e) { problem="Netz- und Dateizugriff erlauben."; }
            catch(OutOfMemoryError e) { problem="Zu wenig Speicher."; }
            catch(Exception e) {
                problem=e instanceof IOException && e.getMessage()!=null?e.getMessage():"Verbindung und Speicherkarte prüfen.";
            }
            String message=null;
            synchronized(this) {
                if(j.cancelled && !j.saved) { j.status="Abgebrochen"; aborted++; }
                else if(problem!=null) { j.status="Fehler · "+problem; failed++; }
                else { j.cancelled=false; j.percent=100; j.status="Gespeichert"; done++; }
                j.release();
                queue.removeElementAt(0);
                history.insertElementAt(j,0);
                if(history.size()>12) history.removeElementAt(12);
                if(queue.size()==0) {
                    running=false;
                    message=done+" gespeichert"+(failed>0?", "+failed+" fehlgeschlagen":"")+
                        (aborted>0?", "+aborted+" abgebrochen":"")+".";
                }
            }
            update();
            if(message!=null) {
                notifyDone(message);
                return;
            }
        }
    }

    private void notifyDone(String message) {
        try {
            Displayable current=display.getCurrent();
            if(stopping || pending()!=0 || current instanceof Alert) return;
            if(current==null) current=panel;
            if(current==null) return;
            if(current.isShown()) { display.vibrate(300); return; }
            // MIDP may defer this alert until the user returns to the application.
            Alert alert=new Alert("Downloads beendet",message,null,AlertType.INFO);
            alert.setTimeout(Alert.FOREVER);
            if(display.getCurrent()==current || display.getCurrent()==null) display.setCurrent(alert,current);
        } catch(Exception unsupported) {}
    }

    void open(Display d,Displayable parent,Maps maps,Podcasts podcasts) {
        panel=new Panel(d,parent,maps,podcasts);
        d.setCurrent(panel);
    }

    private final class Panel extends Canvas implements CommandListener {
        private final Command back=new Command("Zurück",Command.BACK,1);
        private final Command details=new Command("Details",Command.SCREEN,1);
        private final Command minimize=new Command("Minimieren",Command.OK,1);
        private final Command cancel=new Command("Abbrechen",Command.OK,1);
        private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
        private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
        private final Display d;
        private final Displayable parent;
        private final Maps maps;
        private final Podcasts podcasts;
        private int pos,first;
        private Job selected;

        Panel(Display d,Displayable parent,Maps maps,Podcasts podcasts) {
            this.d=d; this.parent=parent; this.maps=maps; this.podcasts=podcasts;
            addCommand(back); addCommand(details); addCommand(minimize);
            setCommandListener(this);
        }

        private Job item() {
            synchronized(Downloads.this) {
                int n=queue.size();
                if(pos<n) return job(pos);
                if(pos-n<history.size()) return (Job)history.elementAt(pos-n);
                return null;
            }
        }

        protected void keyPressed(int key) {
            int action=getGameAction(key);
            if(action==FIRE) commandAction(details,this);
            else if(action==DOWN || action==UP) {
                pos=Math.max(0,Math.min(queue.size()+history.size()-1,pos+(action==DOWN?1:-1)));
                repaint();
            }
        }

        public void commandAction(Command c,Displayable screen) {
            if(screen!=this) {
                if(c==cancel && !selected.finished) selected.cancelled=true;
                d.setCurrent(this);
            } else if(c==back) {
                panel=null;
                if(maps!=null) maps.afterDownloads();
                else if(podcasts!=null) podcasts.afterDownloads();
                else d.setCurrent(parent);
            } else if(c==minimize) {
                d.setCurrent(null);
            }
            else {
                selected=item();
                if(selected==null) return;
                Form f=new Form(selected.podcast?"Podcast":"Karte");
                f.append(selected.title+"\n\n"+selected.status);
                if(!selected.finished && !selected.cancelled && !selected.saved) f.addCommand(cancel);
                f.addCommand(back); f.setCommandListener(this); d.setCurrent(f);
            }
        }

        private void line(Graphics g,String s,Font font,int color,int x,int y) {
            int n=s.length(),width=getWidth()-x-8;
            if(font.stringWidth(s)>width) {
                while(n>0 && font.substringWidth(s,0,n)+font.stringWidth("…")>width) n--;
                s=s.substring(0,n)+"…";
            }
            g.setFont(font); g.setColor(color); g.drawString(s,x,y,Graphics.TOP|Graphics.LEFT);
        }

        protected void paint(Graphics g) {
            int w=getWidth(),h=getHeight(),line=Math.max(normal.getHeight(),bold.getHeight());
            int top=line+14,row=line*2+14,visible=Math.max(1,(h-top-line-8)/row);
            g.setColor(0x10192c); g.fillRect(0,0,w,h);
            synchronized(Downloads.this) {
                int n=queue.size(),total=n+history.size();
                line(g,"Downloads · "+n+" offen",bold,0xffffff,9,6);
                if(total==0) {
                    line(g,"Noch keine Downloads",bold,0x83dfcd,9,top+14);
                    line(g,"Bei Karten oder Podcasts",normal,0xccdaef,9,top+24+line);
                    line(g,"„Laden“ wählen.",normal,0xccdaef,9,top+24+2*line);
                }
                pos=Math.max(0,Math.min(pos,total-1));
                first=Math.max(0,Math.min(pos,Math.max(first,pos-visible+1)));
                for(int i=first;i<total && i<first+visible;i++) {
                    Job j=i<n?job(i):(Job)history.elementAt(i-n);
                    int y=top+(i-first)*row,accent=j.podcast?0xc6a5ff:0x84e7bf;
                    g.setColor(i==pos?0x304364:0x1a2841); g.fillRoundRect(5,y,w-10,row-3,9,9);
                    g.setColor(accent); g.fillRect(9,y+5,3,row-14);
                    line(g,(j.podcast?"MP3 · ":"Karte · ")+j.title,bold,0xffffff,18,y+3);
                    line(g,j.cancelled && !j.finished?"Abbruch …":j.status,normal,j.status.startsWith("Fehler")?0xffab91:accent,18,y+3+line);
                    if(i<n) {
                        g.setColor(0x536786); g.fillRect(18,y+row-8,w-34,3);
                        g.setColor(accent); g.fillRect(18,y+row-8,(w-34)*j.percent/100,3);
                    }
                }
            }
            line(g,"WLAN und Mobilfunk",normal,0xffd487,9,h-line-4);
        }
    }
}
