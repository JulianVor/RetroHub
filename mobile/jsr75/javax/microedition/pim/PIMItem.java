package javax.microedition.pim;

/** Compile-time signature only. Values from the JSR-75 specification. */
public interface PIMItem {
    int ATTR_NONE=0;
    void addString(int field,int attributes,String value);
    void addStringArray(int field,int attributes,String[] value);
    void commit() throws PIMException;
}
