public class SyncSmoke extends RetroHub {
    private static byte[] cameraFrame(byte[] png,int width,boolean mirror) throws Exception {
        java.awt.image.BufferedImage qr=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
        int height=width*3/4;
        java.awt.image.BufferedImage frame=new java.awt.image.BufferedImage(width,height,1);
        java.awt.Graphics2D g=frame.createGraphics();
        g.setColor(java.awt.Color.gray);
        g.fillRect(0,0,width,height);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.rotate(0.055,width/2,height/2);
        int size=height*9/10;
        g.drawImage(qr,(width-size)/2+(mirror?size:0),(height-size)/2,mirror?-size:size,size,null);
        g.dispose();
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(frame,"jpeg",out);
        return out.toByteArray();
    }

    public void startApp() {
        super.startApp();
        try {
            String host="http://127.0.0.1:18770";
            byte[] png=java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("build/sample.png"));
            String digits=Qr.read(png);
            for(int w=160;w<=640;w*=2)
                if(!digits.equals(Qr.read(cameraFrame(png,w,false)))) throw new Exception("JPEG");
            if(!digits.equals(Qr.read(cameraFrame(png,320,true)))) throw new Exception("mirror");
            DeviceLink link=new DeviceLink(host,digits);
            if(!link.send("pair").startsWith("P\t")) throw new Exception("pair");
            try {
                link.send("calendar");
                throw new Error("forged response accepted");
            } catch(org.bouncycastle.crypto.InvalidCipherTextException expected) {}
            link.save();
            link.clear();
            if(DeviceLink.restore(host+"/other")!=null) throw new Exception("host");
            link=DeviceLink.restore(host);
            DeviceLink.forget();
            if(DeviceLink.restore(host)!=null) throw new Exception("forget");
            if(!link.warmIfFirst() || link.warmIfFirst()) throw new Exception("startup");
            byte[] sky=loadWeather(host,link);
            if(sky[1]!=50 || !decode(sky).startsWith("Köln\n")) throw new Exception("weather");
            if(new Departures(null,link.send("bus 2"),5).page()!=0) throw new Exception("bus");
            String groups=link.send("quick open tasks");
            String id=groups.substring(groups.lastIndexOf('\n')+1).substring(0,24);
            String tasks=link.send("list "+id);
            if(tasks.indexOf("Brötchen")==-1) throw new Exception("load");
            String ref=tasks.substring(tasks.indexOf('\n')+1).substring(0,24);
            if(!link.send("done "+ref).startsWith("T\t0\t7\tB")) throw new Exception("done");
            if(!link.send("sources").startsWith("S")) throw new Exception("sources");
            if(!link.send("open tasks").startsWith("T")) throw new Exception("last list");
            String cal=link.send("calendar");
            if(link.send("list "+cal.substring(cal.indexOf('\n')+1).substring(0,24)).indexOf("Termin")==-1)
                throw new Exception("calendar");
            if(!link.send("close").equals("OK")) throw new Exception("close");
            System.out.println("SYNC_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }
}
