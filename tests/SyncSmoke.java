public class SyncSmoke extends RetroHub {
    public void startApp() {
        super.startApp();
        try {
            DeviceLink link=new DeviceLink("http://127.0.0.1:18770","0000100002000030000400005000060000700008");
            if(!link.send("pair").startsWith("P\t")) throw new Exception("pair");
            try {
                link.send("calendar");
                throw new Error("forged response accepted");
            } catch(org.bouncycastle.crypto.InvalidCipherTextException expected) {}
            String groups=link.send("tasks");
            String id=groups.substring(groups.lastIndexOf('\n')+1).substring(0,24);
            String tasks=link.send("list "+id);
            if(tasks.indexOf("Brötchen")==-1) throw new Exception("load");
            String ref=tasks.substring(tasks.indexOf('\n')+1).substring(0,24);
            if(!link.send("done "+ref).equals("OK")) throw new Exception("done");
            String cal=link.send("calendar");
            if(link.send("list "+cal.substring(cal.indexOf('\n')+1).substring(0,24)).indexOf("Termin")==-1)
                throw new Exception("calendar");
            if(!link.send("close").equals("OK")) throw new Exception("close");
            System.out.println("SYNC_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }
}
