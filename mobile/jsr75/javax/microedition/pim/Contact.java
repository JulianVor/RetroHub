package javax.microedition.pim;

/** Compile-time signature only. Values from the JSR-75 specification. */
public interface Contact extends PIMItem {
    int ADDR=100, EMAIL=103, FORMATTED_NAME=105, NAME=106, ORG=109, TEL=115, TITLE=116;
    int ATTR_FAX=4, ATTR_HOME=8, ATTR_MOBILE=16, ATTR_OTHER=32, ATTR_WORK=512;
    int NAME_FAMILY=0, NAME_GIVEN=1;
    int ADDR_STREET=2, ADDR_LOCALITY=3, ADDR_POSTALCODE=5, ADDR_COUNTRY=6;
}
