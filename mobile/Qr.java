import javax.microedition.lcdui.Image;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

public final class Qr extends LuminanceSource {
    private final byte[] pixels;

    private Qr(Image image,int step) {
        super(image.getWidth()/step,image.getHeight()/step);
        int w=getWidth();
        pixels=new byte[w*getHeight()];
        int[] row=new int[w*step];
        for(int y=0;y<getHeight();y++) {
            image.getRGB(row,0,w*step,0,y*step,w*step,1);
            for(int x=0;x<w;x++) pixels[y*w+x]=(byte)(row[x*step]>>>8);
        }
    }

    public byte[] getRow(int y,byte[] row) {
        int w=getWidth();
        if(row==null || row.length<w) row=new byte[w];
        System.arraycopy(pixels,y*w,row,0,w);
        return row;
    }

    public byte[] getMatrix() { return pixels; }

    private static int word(byte[] b,int at) {
        return ((b[at]&255)<<8)|(b[at+1]&255);
    }

    // Reject oversized native photos before allocating a decoded image.
    static boolean fits(byte[] b) {
        int w=0,h=0;
        if(b.length>=24 && word(b,0)==0x8950 && word(b,2)==0x4e47
                && word(b,16)==0 && word(b,20)==0) {
            w=word(b,18);
            h=word(b,22);
        } else if(b.length>=4 && word(b,0)==0xffd8) {
            int p=2;
            while(p+8<b.length && (b[p]&255)==255) {
                int marker=b[p+1]&255;
                if(marker==255) { p++; continue; }
                if(marker>=192 && marker<=194) {
                    h=word(b,p+5);
                    w=word(b,p+7);
                    break;
                }
                int len=word(b,p+2);
                if(len<2 || marker==218) break;
                p+=2+len;
            }
        }
        return w>=1 && h>=1 && w<=640 && h<=640 && w*h<=307200;
    }

    static Image image(byte[] b) {
        if(!fits(b)) throw new IllegalArgumentException();
        return Image.createImage(b,0,b.length);
    }

    public static String read(byte[] jpeg) throws Exception {
        return decode(image(jpeg));
    }

    public static String decode(Image image) throws Exception {
        Qr gray=new Qr(image,image.getWidth()*image.getHeight()>76800?2:1);
        String value;
        try {
            value=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(gray))).getText();
        } catch(ReaderException uneven) {
            try {
                value=new QRCodeReader().decode(new BinaryBitmap(new GlobalHistogramBinarizer(gray))).getText();
            } catch(ReaderException retry) {
                // Some camera drivers return a mirrored frame. Reuse the pixel buffer.
                int w=gray.getWidth();
                for(int start=0;start<gray.pixels.length;start+=w) {
                    for(int i=start,j=start+w-1;i<j;i++,j--) {
                        byte tmp=gray.pixels[i];
                        gray.pixels[i]=gray.pixels[j];
                        gray.pixels[j]=tmp;
                    }
                }
                value=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(gray))).getText();
            }
        }
        if(value.length()!=40) throw new IllegalArgumentException();
        for(int i=0;i<40;i++)
            if(value.charAt(i)<'0' || value.charAt(i)>'9') throw new IllegalArgumentException();
        return value;
    }
}
