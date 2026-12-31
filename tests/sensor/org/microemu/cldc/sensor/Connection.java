package org.microemu.cldc.sensor;

import java.io.IOException;
import javax.microedition.sensor.*;

public class Connection implements org.microemu.microedition.io.ConnectionImplementation {
    public javax.microedition.io.Connection openConnection(String name,int mode,boolean timeouts) throws IOException {
        if(SensorManager.denied) throw new SecurityException();
        if(name.indexOf("handsfree")>=0) {
            SensorManager.plugOpen=true;
            return new SensorConnection() {
                public Data[] getData(int count) throws IOException {
                    if(!SensorManager.plugOpen) throw new IOException();
                    return new Data[]{data(SensorManager.plugged)};
                }
                public void close() { SensorManager.plugOpen=false; }
            };
        }
        SensorManager.open=true;
        return new SensorConnection() {
            public Data[] getData(int count) throws IOException {
                if(!SensorManager.open) throw new IOException();
                SensorManager.reads++;
                return new Data[]{data(SensorManager.x),data(SensorManager.y),data(SensorManager.z)};
            }
            public void close() { SensorManager.open=false; }
        };
    }

    private static Data data(final int value) {
        return new Data() {
            public ChannelInfo getChannelInfo() { return new ChannelInfo() { public int getDataType() { return TYPE_INT; } }; }
            public int[] getIntValues() { return new int[]{value}; }
            public Object[] getObjectValues() { throw new IllegalStateException(); }
            public double[] getDoubleValues() { throw new IllegalStateException(); }
        };
    }
}
