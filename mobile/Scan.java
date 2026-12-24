import javax.microedition.lcdui.*;
import javax.microedition.media.*;
import javax.microedition.media.control.VideoControl;

final class Scan extends Canvas implements CommandListener,Runnable {
    private final PhonePlanner owner;
    private final Command shoot=new Command("Scannen",Command.OK,1);
    private Player player;
    private VideoControl video;
    private boolean ready,stopped;

    private final boolean photo;
    Scan(PhonePlanner owner,boolean photo) {
        this.photo=photo;
        this.owner=owner;
        addCommand(new Command("Zurück",Command.BACK,1));
        setCommandListener(this);
    }

    protected void paint(Graphics g) {
        g.setColor(0);
        g.fillRect(0,0,getWidth(),getHeight());
        g.setColor(0xffffff);
        g.drawString(ready?"QR mittig · Scannen":"Bitte warten …",getWidth()/2,0,Graphics.TOP|Graphics.HCENTER);
    }

    protected void keyPressed(int key) {
        if(getGameAction(key)==FIRE) commandAction(shoot,this);
    }

    public synchronized void commandAction(Command c,Displayable d) {
        if(c!=shoot) { stop(); owner.scanned(null,null); }
        else if(ready && !stopped) {
            ready=false;
            removeCommand(shoot);
            new Thread(this).start();
        }
    }

    synchronized void stop() {
        stopped=true;
        if(player!=null) player.close();
        player=null;
        video=null;
    }

    public void run() {
        String phase="K1 · Kamerastart";
        try {
            if(player==null) {
                Player p=Manager.createPlayer(photo?"capture://image":"capture://video");
                synchronized(this) {
                    if(stopped) { p.close(); return; }
                    player=p;
                }
                p.realize();
                video=(VideoControl)p.getControl("VideoControl");
                video.initDisplayMode(VideoControl.USE_DIRECT_VIDEO,this);
                int w=Math.min(getWidth(),(getHeight()-24)*4/3);
                video.setDisplayLocation((getWidth()-w)/2,24);
                video.setDisplaySize(w,w*3/4);
                video.setVisible(true);
                p.start();
                synchronized(this) {
                    if(!stopped) { ready=true; addCommand(shoot); repaint(); }
                }
                return;
            }
            phase="K2 · Aufnahmeformat";
            String formats=System.getProperty("video.snapshot.encodings");
            byte[] data;
            try {
                data=Snapshot.take(video,formats);
            } catch(MediaException ex) {
                String info=formats==null?"keine Formate":formats.substring(0,Math.min(96,formats.length()));
                finish(null,(photo?"K2 Foto":"K2 Video")+" · "+ex.getMessage()+"\n"+info);
                return;
            }
            synchronized(this) {
                if(stopped) return;
                player.close();
                player=null;
                video=null;
            }
            phase="K3 · Bildformat";
            Image image=Qr.image(data);
            data=null;
            String size=image.getWidth()+"x"+image.getHeight();
            phase="K4 · QR "+size;
            try {
                finish(Qr.decode(image),null);
            } catch(com.google.zxing.ReaderException ex) {
                finish(null,phase+" · Nicht lesbar. Code am PC vergrößern. Weißen Rand ganz im Bild lassen.");
            } catch(IllegalArgumentException ex) {
                finish(null,"K5 · Kein gültiger RetroHub-Code.");
            }
        } catch(SecurityException ex) {
            finish(null,phase+" · Kamerazugriff erlauben.");
        } catch(OutOfMemoryError ex) {
            finish(null,phase+" · Zu wenig Speicher. App neu starten.");
        } catch(Throwable ex) {
            String name=ex.getClass().getName();
            finish(null,phase+" · "+name.substring(name.lastIndexOf('.')+1));
        }
    }

    private synchronized void finish(String value,String error) {
        if(stopped) return;
        stop();
        owner.scanned(value,error);
    }
}
