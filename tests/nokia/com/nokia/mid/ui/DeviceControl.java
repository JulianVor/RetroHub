package com.nokia.mid.ui;
/** Fake: knows the lights 0 and 1. */
public class DeviceControl {
    public static volatile String last="";
    public static void setLights(int number,int level) {
        if(number>1) throw new IllegalArgumentException();
        last=number+" "+level;
    }
}
