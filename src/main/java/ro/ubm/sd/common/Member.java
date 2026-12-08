package ro.ubm.sd.common;

import java.net.InetAddress;

/** A discovered node.*/
public record Member(String id, InetAddress adresa, int port, boolean coordonator, long ultimulAnunt) {

    @Override
    public String toString() {
        return id + "@" + adresa.getHostAddress() + ":" + port;
    }
}
