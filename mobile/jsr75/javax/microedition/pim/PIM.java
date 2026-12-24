package javax.microedition.pim;

/** Compile-time signature only. Values from the JSR-75 specification. */
public abstract class PIM {
    public static final int CONTACT_LIST=1, WRITE_ONLY=2;
    protected PIM() {}
    public static PIM getInstance() { return null; }
    public abstract PIMList openPIMList(int type,int mode) throws PIMException;
}
