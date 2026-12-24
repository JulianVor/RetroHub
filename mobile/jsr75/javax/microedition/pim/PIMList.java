package javax.microedition.pim;

/** Compile-time signature only. Values from the JSR-75 specification. */
public interface PIMList {
    boolean isSupportedField(int field);
    boolean isSupportedArrayElement(int field,int element);
    int stringArraySize(int field);
    void close() throws PIMException;
}
