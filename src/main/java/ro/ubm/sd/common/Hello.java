package ro.ubm.sd.common;

/** UDP multicast: {"tip":"HELLO","id":"n2","port":7002,"coordonator":false}. */
public record Hello(String tip, String id, Integer port, Boolean coordonator) {

    public static Hello of(String id, int port, boolean coordonator) {
        return new Hello("HELLO", id, port, coordonator);
    }
}
