import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Paths;
import javax.microedition.media.MediaException;
import javax.microedition.media.control.VideoControl;

public class SnapshotSmoke {
    public static void main(String[] args) throws Exception {
        byte[] image=Files.readAllBytes(Paths.get("build/sample.png"));
        String exact="encoding=JPEG&width=320&height=240&quality=80";
        for(String accepted:new String[]{null,exact,"encoding=jpeg&width=640&height=480","none"}) {
            VideoControl driver=(VideoControl)Proxy.newProxyInstance(SnapshotSmoke.class.getClassLoader(),
                new Class[]{VideoControl.class},(proxy,method,params)->{
                    if(java.util.Objects.equals(accepted,params[0])) return image;
                    if(params[0]==null && accepted!=null && accepted.startsWith("encoding=jpeg")) {
                        byte[] huge=image.clone();
                        huge[18]=10;
                        return huge;
                    }
                    throw new MediaException("driver rejected format");
                });
            try {
                if(Snapshot.take(driver,exact)!=image || "none".equals(accepted)) throw new AssertionError();
            } catch(MediaException ex) {
                if(!"none".equals(accepted) || ex.getMessage().indexOf("driver rejected format")<0) throw ex;
            }
        }
        System.out.println("SNAPSHOT_OK");
    }
}
