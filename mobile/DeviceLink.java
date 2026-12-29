import java.io.*;
import javax.microedition.io.*;
import javax.microedition.rms.RecordStore;
import org.bouncycastle.crypto.modes.GCMSIVBlockCipher;
import org.bouncycastle.crypto.params.AEADParameters;
import org.bouncycastle.crypto.params.KeyParameter;

/** Only explicitly approved device keys persist in suite-private RMS. */
public final class DeviceLink {
    private final byte[] key=new byte[16];
    private long counter;
    private int requests;
    private boolean warmed;
    private final String base;

    public DeviceLink(String base,String digits) throws Exception {
        this.base=base;
        if(digits.length()!=40) throw new IllegalArgumentException();
        for(int i=0;i<8;i++) {
            int word=Integer.parseInt(digits.substring(i*5,i*5+5));
            if(word<0 || word>65535) throw new IllegalArgumentException();
            key[2*i]=(byte)(word>>>8);
            key[2*i+1]=(byte)word;
        }
        allocate();
    }

    private DeviceLink(String base, DataInputStream in) throws Exception {
        this.base=base;
        in.readFully(key);
        allocate();
    }

    public static DeviceLink restore(String base) throws Exception {
        RecordStore db=RecordStore.openRecordStore("rh-device",true);
        try {
            if(db.getNumRecords()==0) return null;
            DataInputStream in=new DataInputStream(new ByteArrayInputStream(db.getRecord(1)));
            return base.equals(in.readUTF()) ? new DeviceLink(base,in) : null;
        } finally { db.closeRecordStore(); }
    }

    public void save() throws Exception {
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(buf);
        out.writeUTF(base);
        out.write(key);
        byte[] record=buf.toByteArray();
        RecordStore db=RecordStore.openRecordStore("rh-device",true);
        try {
            if(db.getNumRecords()==0) db.addRecord(record,0,record.length);
            else db.setRecord(1,record,0,record.length);
        } finally { db.closeRecordStore(); }
    }

    public static void forget() throws Exception {
        Gallery.forget();
        RecordStore.deleteRecordStore("rh-device");
    }

    private void allocate() throws Exception {
        // Allocate a fresh range before the first send, including after clock rollback.
        RecordStore db=RecordStore.openRecordStore("rh-sequence",true);
        try {
            long first=System.currentTimeMillis();
            if(db.getNumRecords()>0) {
                byte[] prior=db.getRecord(1);
                first=Math.max(first,new DataInputStream(new ByteArrayInputStream(prior)).readLong()+1);
            }
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            new DataOutputStream(bytes).writeLong(first);
            if(db.getNumRecords()==0) db.addRecord(bytes.toByteArray(),0,8);
            else db.setRecord(1,bytes.toByteArray(),0,8);
            counter=first<<16;
        } finally { db.closeRecordStore(); }
    }

    public void clear() {
        for(int i=0;i<key.length;i++) key[i]=0;
    }

    private byte[] crypt(boolean encrypt,byte[] nonce,byte[] body) throws Exception {
        GCMSIVBlockCipher cipher=new GCMSIVBlockCipher();
        cipher.init(encrypt,new AEADParameters(new KeyParameter(key),128,nonce,
                    "RetroHub W995 /v1/sync 1".getBytes("UTF-8")));
        byte[] out=new byte[cipher.getOutputSize(body.length)];
        int n=cipher.processBytes(body,0,body.length,out,0);
        if(n+cipher.doFinal(out,n)!=out.length) throw new IOException();
        return out;
    }

    public synchronized boolean warmIfFirst() throws Exception {
        if(requests!=0) return false;
        warmed="OK".equals(send("warm"));
        return warmed;
    }

    public synchronized String send(String command) throws Exception {
        if(!warmed && command.startsWith("quick ")) command=command.substring(6);
        return new String(exchange((byte)'Q',command.getBytes("UTF-8"),5000),"UTF-8");
    }

    public synchronized byte[] cover(String id) throws Exception {
        return exchange((byte)'Q',("pod cover "+id).getBytes("UTF-8"),5000);
    }

    public synchronized byte[] showCover(String id) throws Exception {
        return exchange((byte)'Q',("pod showart "+id).getBytes("UTF-8"),5000);
    }

    public synchronized byte[] podcast(String token,int offset) throws Exception {
        if(requests>=60000) { allocate(); requests=0; }
        return exchange((byte)'Q',("pod part "+token+" "+offset).getBytes("UTF-8"),32803);
    }

    /** Map lists and blocks. */
    public synchronized byte[] fetch(String command) throws Exception {
        if(requests>=60000) { allocate(); requests=0; }
        return exchange((byte)'Q',command.getBytes("UTF-8"),32803);
    }

    /** Photo parts. A long upload may use up the counter range, then a new one starts. */
    public synchronized String bulk(byte[] body) throws Exception {
        if(requests>=60000) { allocate(); requests=0; }
        return new String(exchange((byte)'P',body,5000),"UTF-8");
    }

    private byte[] exchange(byte kind,byte[] body,int limit) throws Exception {
        if(++requests>=65536) throw new IOException();
        counter++;
        byte[] nonce={82,72,kind,49,0,0,0,0,0,0,0,0};
        for(int i=0;i<8;i++) nonce[11-i]=(byte)(counter>>>(8*i));
        byte[] sealed=crypt(true,nonce,body);
        HttpConnection c=(HttpConnection)Connector.open(base+"/v1/sync",Connector.READ_WRITE,true);
        try {
            c.setRequestMethod(HttpConnection.POST);
            c.setRequestProperty("Content-Type","application/octet-stream");
            c.setRequestProperty("Content-Length",Integer.toString(12+sealed.length));
            OutputStream out=c.openOutputStream();
            try { out.write(nonce); out.write(sealed); }
            finally { out.close(); }
            int status=c.getResponseCode();
            if(status!=200) throw new IOException("HTTP "+status);
            if(c.getLength()<29 || c.getLength()>limit) throw new IOException("Länge "+c.getLength());
            DataInputStream in=c.openDataInputStream();
            try {
                nonce[2]=65;
                for(int j=0;j<12;j++) if(in.readByte()!=nonce[j]) throw new IOException();
                byte[] data=new byte[(int)c.getLength()-12];
                in.readFully(data);
                return crypt(false,nonce,data);
            } finally { in.close(); }
        } finally { c.close(); }
    }
}
