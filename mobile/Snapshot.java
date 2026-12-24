import javax.microedition.media.MediaException;
import javax.microedition.media.control.VideoControl;
import java.util.Vector;

/** Use the exact MMAPI strings advertised by the device, including case and quality. */
final class Snapshot {
    private static int dimension(String spec,String key) {
        int start=spec.indexOf("&"+key+"=");
        if(start<0) return 0;
        start+=key.length()+2;
        int end=spec.indexOf('&',start);
        try { return Integer.parseInt(spec.substring(start,end<0?spec.length():end)); }
        catch(NumberFormatException e) { return -1; }
    }

    private static void add(Vector formats,String spec) {
        if(!formats.contains(spec)) formats.addElement(spec);
    }

    static byte[] take(VideoControl video,String advertised) throws MediaException {
        Vector formats=new Vector();
        boolean allowDefault=true;
        if(advertised!=null) {
            String rest=advertised.trim();
            boolean first=true;
            while(rest.length()>0) {
                int end=rest.indexOf(' ');
                String spec=end<0?rest:rest.substring(0,end);
                String lower=spec.toLowerCase();
                int w=dimension(lower,"width"), h=dimension(lower,"height");
                boolean safe=w>=0 && h>=0 && w<=640 && h<=640 && w*h<=307200;
                if(first) allowDefault=safe;
                first=false;
                if(safe && lower.startsWith("encoding=")) add(formats,spec);
                if(end<0) break;
                rest=rest.substring(end+1).trim();
            }
        }
        // Some drivers accept only the native default (null), even for JPEG.
        if(allowDefault) formats.insertElementAt(null,0);
        add(formats,"encoding=jpeg&width=320&height=240");
        add(formats,"encoding=jpeg&width=640&height=480");
        add(formats,"encoding=jpeg&width=240&height=320");
        add(formats,"encoding=jpeg&width=176&height=144");
        add(formats,"encoding=jpeg&width=160&height=120");
        add(formats,"encoding=png&width=160&height=120");
        if(allowDefault) add(formats,"encoding=jpeg");
        String cause="leer";
        for(int i=0;i<formats.size();i++) {
            try {
                byte[] data=video.getSnapshot((String)formats.elementAt(i));
                if(data!=null && data.length>0) {
                    if(data.length<=180000 && Qr.fits(data)) return data;
                    cause="zu gross oder unbekanntes Bildformat";
                }
            } catch(MediaException ex) {
                if(i==0) cause=ex.getMessage()==null?"MediaException":ex.getMessage();
            } catch(IllegalArgumentException ex) {
                if(i==0) cause="Parameter";
            }
        }
        if(cause.length()>60) cause=cause.substring(0,60);
        throw new MediaException(cause+" · "+formats.size()+" Versuche");
    }
}
