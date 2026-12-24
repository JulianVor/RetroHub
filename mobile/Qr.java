import javax.microedition.lcdui.Image;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

public final class Qr extends LuminanceSource {
    private final byte[] pixels;

    private Qr(Image image) {
        super(image.getWidth(),image.getHeight());
        int w=getWidth();
        pixels=new byte[w*getHeight()];
        int[] row=new int[w];
        for(int y=0;y<getHeight();y++) {
            image.getRGB(row,0,w,0,y,w,1);
            for(int x=0;x<w;x++) pixels[y*w+x]=(byte)(row[x]>>>8);
        }
    }

    public byte[] getRow(int y,byte[] row) {
        int w=getWidth();
        if(row==null || row.length<w) row=new byte[w];
        System.arraycopy(pixels,y*w,row,0,w);
        return row;
    }

    public byte[] getMatrix() { return pixels; }

    public static String read(byte[] jpeg) throws Exception {
        Qr gray=new Qr(Image.createImage(jpeg,0,jpeg.length));
        BinaryBitmap bitmap=new BinaryBitmap(new HybridBinarizer(gray));
        String value=new QRCodeReader().decode(bitmap).getText();
        if(value.length()!=40) throw new IllegalArgumentException();
        for(int i=0;i<40;i++)
            if(value.charAt(i)<'0' || value.charAt(i)>'9') throw new IllegalArgumentException();
        return value;
    }
}
