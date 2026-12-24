package javax.microedition.pim;

/** Fake phone book: one value per type, no fax, one mail, commits recorded as text. */
public class PIM {
    public static final int CONTACT_LIST=1, WRITE_ONLY=2;
    public static final java.util.List<String> saved=new java.util.ArrayList<>();
    public static boolean denied;

    public static PIM getInstance() { return new PIM(); }

    public PIMList openPIMList(int type,int mode) {
        if(type!=1 || mode!=2) throw new IllegalArgumentException();
        if(denied) throw new SecurityException();
        return new ContactList() {
            public boolean isSupportedField(int field) { return field!=Contact.FORMATTED_NAME && field!=Contact.TITLE; }
            public boolean isSupportedArrayElement(int field,int element) { return !(field==Contact.ADDR && element==Contact.ADDR_COUNTRY); }
            public int stringArraySize(int field) { return field==Contact.NAME?5:7; }
            public void close() {}
            public Contact createContact() {
                final java.util.TreeMap<String,String> data=new java.util.TreeMap<>();
                return new Contact() {
                    public void addString(int field,int attributes,String value) {
                        boolean known=field==TEL && (attributes==ATTR_MOBILE || attributes==ATTR_HOME) || field==EMAIL && attributes==ATTR_HOME
                            || field==ORG && attributes==ATTR_NONE;
                        if(!known || data.putIfAbsent(field+"/"+attributes,value)!=null) throw new RuntimeException("full");
                    }
                    public void addStringArray(int field,int attributes,String[] value) {
                        data.put(field+"/"+attributes,java.util.Arrays.toString(value));
                    }
                    public void commit() { saved.add(data.toString()); }
                };
            }
        };
    }
}
