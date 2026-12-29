import java.io.*;
import java.nio.file.*;

/** Decodes files and writes raw RGB next to them. tests/test_jpeg.py compares with Pillow. */
public class JpegCheck {
    public static void main(String[] a) throws Exception {
        for(String name:a) {
            String result;
            try {
                Jpeg j=new Jpeg(new FileInputStream(name));
                j.head(false);
                result=j.width+" "+j.height+" "+j.orientation+" "+(j.thumb==null?0:j.thumb.length);
                if(!j.fits()) result+=" no";
                else {
                    long t=System.nanoTime();
                    j.decode(null);
                    int w=300, h=400;
                    int[] out=new int[w*h];
                    int[] size=Jpeg.render(j.pixels,j.pixelWidth,j.pixelHeight,j.orientation,w,h,1,0,0,out);
                    result+=" "+size[0]+" "+size[1]+" "+j.pixelWidth+" "+j.pixelHeight;
                    raw(name+".small",out,size[0]*size[1]);
                    raw(name+".raw",j.pixels,j.pixels.length);
                    int[] turned=Jpeg.render(j.pixels,j.pixelWidth,j.pixelHeight,Jpeg.turned(j.orientation),w,h,1,0,0,out);
                    raw(name+".turned",out,turned[0]*turned[1]);
                    result+=" "+turned[0]+" "+turned[1];
                }
            } catch(IOException ex) { result="broken"; }
            System.out.println(result);
        }
    }

    private static void raw(String name,int[] p,int n) throws IOException {
        byte[] b=new byte[3*n];
        for(int i=0;i<n;i++) { b[3*i]=(byte)(p[i]>>16); b[3*i+1]=(byte)(p[i]>>8); b[3*i+2]=(byte)p[i]; }
        Files.write(Paths.get(name),b);
    }
}
