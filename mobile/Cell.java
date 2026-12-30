import java.util.Hashtable;

/** Rough position from the mobile network cell. Sony Ericsson names the cell to every app, the server knows where it is. */
final class Cell implements Runnable {
    static final String NONE="Das Handy nennt gerade keine Funkzelle. Bitte prüfen, ob es Mobilfunkempfang hat und der Flugmodus aus ist.";
    private static final int EVERY=10000;
    private final MapView view;
    private final DeviceLink link;
    private boolean stopped;

    private Cell(MapView view,DeviceLink link) { this.view=view; this.link=link; }

    /** Question to the server about the current cell, or null. */
    static String command() {
        String land=value("cmcc"), net=value("cmnc");
        if(land==null || net==null) { land=value("mcc"); net=value("mnc"); }
        String area=value("lac"), cell=value("cellid");
        return land==null || net==null || area==null || cell==null?null:"cell "+land+" "+net+" "+area+" "+cell;
    }

    private static String value(String name) {
        String text;
        try { text=System.getProperty("com.sonyericsson.net."+name); }
        catch(RuntimeException denied) { return null; }
        text=text==null?"":text.trim();
        if(text.length()==0 || text.length()>8) return null;
        for(int i=0;i<text.length();i++) if(Character.digit(text.charAt(i),16)<0) return null;
        return text;
    }

    /** Numbers of a "C" reply: latitude, longitude, accuracy in metres. Null for a refusal. */
    static int[] spot(String reply) {
        if(!reply.startsWith("C\t")) return null;
        int a=reply.indexOf('\t',2), b=reply.indexOf('\t',a+1);
        return new int[]{Integer.parseInt(reply.substring(2,a)),Integer.parseInt(reply.substring(a+1,b)),Integer.parseInt(reply.substring(b+1))};
    }

    static String refusal(String reply) { return reply.startsWith("E\t")?reply.substring(2):"Bitte Server und App aktualisieren."; }

    /** Follows the cell for the map. Returns a handle for stop(). */
    static Cell start(MapView view,DeviceLink link) {
        Cell c=new Cell(view,link);
        new Thread(c).start();
        return c;
    }

    synchronized void stop() { stopped=true; notifyAll(); }

    /** The server is only asked about cells that are new since the start. */
    public void run() {
        Hashtable seen=new Hashtable();
        String last=null;
        while(true) {
            String now=command();
            if(now==null) {
                if(last==null) { view.trackFailed(this,NONE); return; }
            } else if(!now.equals(last)) try {
                String reply=(String)seen.get(now);
                if(reply==null) {
                    reply=link.send(now);
                    // A service that does not answer now may do so later.
                    if(!reply.startsWith("E\tOrtungsdienst")) seen.put(now,reply);
                }
                int[] spot=spot(reply);
                if(spot==null) view.cellUnknown(this,refusal(reply));
                else view.located(this,spot[0]/100000d,spot[1]/100000d,spot[2],0,-1);
                last=seen.containsKey(now)?now:"";
            } catch(Exception offline) {
                view.cellUnknown(this,"Keine Verbindung zum Server.");
                last="";
            }
            synchronized(this) {
                if(!stopped) try { wait(EVERY); } catch(InterruptedException ex) { return; }
                if(stopped) return;
            }
        }
    }
}
