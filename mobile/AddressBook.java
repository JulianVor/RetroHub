import javax.microedition.pim.*;

/** Creates one phone book entry through JSR-75. Write access only, nothing is read from the phone. */
final class AddressBook implements Runnable {
    private final PhonePlanner owner;
    private final String person;
    private ContactList book;
    private Contact entry;
    private int lost;

    AddressBook(PhonePlanner owner,String person) {
        this.owner=owner;
        this.person=person;
    }

    public void run() {
        boolean done=false;
        String text;
        try {
            if(System.getProperty("microedition.pim.version")==null) text="Dieses Gerät lässt Apps keine Kontakte anlegen.";
            else {
                String name=create();
                done=true;
                text="Im Telefon gespeichert: "+name+(lost==0?"":"\n\nNicht ins Telefonbuch gepasst: "+lost+(lost==1?" Angabe.":" Angaben."));
            }
        } catch(SecurityException ex) { text="Zugriff auf das Telefonbuch wurde nicht erlaubt. Es wurde nichts gespeichert."; }
        catch(Throwable ex) { text="Speichern fehlgeschlagen. Bitte im Telefonbuch prüfen, ob Platz frei ist."; }
        finally { try { if(book!=null) book.close(); } catch(Throwable ignored) {} }
        owner.saved(done,text);
    }

    private String create() throws PIMException {
        String[] lines=PhonePlanner.split(person,'\n');
        String[] head=PhonePlanner.split(lines[0],'\t');
        book=(ContactList)PIM.getInstance().openPIMList(PIM.CONTACT_LIST,PIM.WRITE_ONLY);
        entry=book.createContact();
        name(head[1],head[2],head[3]);
        boolean company=false,title=false;
        for(int i=1;i<lines.length;i++) {
            String[] p=PhonePlanner.split(lines[i],'\t');
            char kind=p[0].charAt(0);
            boolean ok=true;
            if(kind=='T') {
                String number=dial(p[2]);
                ok=number.length()>0 && add(Contact.TEL,attribute(p[3]),number);
            } else if(kind=='E') ok=add(Contact.EMAIL,attribute(p[3]),p[2]);
            else if(kind=='O') { ok=!company && add(Contact.ORG,PIMItem.ATTR_NONE,p[2]); company|=ok; }
            else if(kind=='P') { ok=!title && add(Contact.TITLE,PIMItem.ATTR_NONE,p[2]); title|=ok; }
            else if(kind=='A') ok=address(p);
            else ok=false;
            if(!ok) lost++;
        }
        entry.commit();
        return head[1];
    }

    private void name(String shown,String given,String family) {
        if(given.length()==0 && family.length()==0) given=shown;
        if(book.isSupportedField(Contact.NAME)) {
            boolean first=book.isSupportedArrayElement(Contact.NAME,Contact.NAME_GIVEN);
            boolean last=book.isSupportedArrayElement(Contact.NAME,Contact.NAME_FAMILY);
            String[] parts=new String[book.stringArraySize(Contact.NAME)];
            if(first && last) {
                if(given.length()>0) parts[Contact.NAME_GIVEN]=given;
                if(family.length()>0) parts[Contact.NAME_FAMILY]=family;
            } else if(first) parts[Contact.NAME_GIVEN]=shown;
            else parts[Contact.NAME_FAMILY]=shown;
            entry.addStringArray(Contact.NAME,PIMItem.ATTR_NONE,parts);
        } else entry.addString(Contact.FORMATTED_NAME,PIMItem.ATTR_NONE,shown);
    }

    private boolean address(String[] p) {
        if(!book.isSupportedField(Contact.ADDR)) return false;
        int[] at={Contact.ADDR_STREET,Contact.ADDR_POSTALCODE,Contact.ADDR_LOCALITY,Contact.ADDR_COUNTRY};
        String[] parts=new String[book.stringArraySize(Contact.ADDR)];
        boolean any=false;
        for(int i=0;i<4;i++) if(p[4+i].length()>0 && book.isSupportedArrayElement(Contact.ADDR,at[i])) {
            parts[at[i]]=p[4+i];
            any=true;
        }
        if(!any) return false;
        try { entry.addStringArray(Contact.ADDR,attribute(p[3]),parts); return true; }
        catch(RuntimeException full) { return false; }
    }

    /** Phones often keep one value per type. Then the next free type takes it. */
    private boolean add(int field,int attribute,String value) {
        if(!book.isSupportedField(field)) return false;
        int[] tries={attribute,Contact.ATTR_OTHER,Contact.ATTR_MOBILE,Contact.ATTR_HOME,Contact.ATTR_WORK,PIMItem.ATTR_NONE};
        for(int i=0;i<tries.length;i++) {
            if(i>0 && (tries[i]==attribute || attribute==PIMItem.ATTR_NONE)) continue;
            try { entry.addString(field,tries[i],value); return true; }
            catch(RuntimeException full) {}
        }
        return false;
    }

    private static int attribute(String code) {
        char c=code.length()==0?'O':code.charAt(0);
        return c=='M'?Contact.ATTR_MOBILE:c=='H'?Contact.ATTR_HOME:c=='W'?Contact.ATTR_WORK:c=='F'?Contact.ATTR_FAX:Contact.ATTR_OTHER;
    }

    static String dial(String text) {
        StringBuffer out=new StringBuffer();
        // The German (0) after a country code is not dialled.
        int skip=text.startsWith("+")?text.indexOf("(0)"):-1;
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            if(skip>=0 && i==skip+1) continue;
            if(c>='0' && c<='9' || c=='*' || c=='#' || c=='+' && out.length()==0) out.append(c);
        }
        return out.toString();
    }
}
