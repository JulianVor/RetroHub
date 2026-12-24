import javax.microedition.lcdui.*;
import javax.microedition.media.*;
import javax.microedition.media.control.VideoControl;

final class Scan extends Canvas implements CommandListener,Runnable {
    private final PhonePlanner owner;
    private final Command shoot=new Command("Scannen",Command.OK,1);
    private Player player;
    private VideoControl video;
    private boolean ready,stopped;

    Scan(PhonePlanner owner) {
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
        if(c!=shoot) { stop(); owner.scanned(null,false); }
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
        try {
            if(player==null) {
                Player p=Manager.createPlayer("capture://video");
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
            byte[] data=video.getSnapshot("encoding=jpeg&width=320&height=240");
            player.close();
            if(data.length>100000) throw new IllegalArgumentException();
            finish(Qr.read(data));
        } catch(Throwable ex) { finish(null); }
    }

    private synchronized void finish(String value) {
        if(stopped) return;
        stop();
        owner.scanned(value,true);
    }
}
