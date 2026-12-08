package ro.ubm.sd.common;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

/**
 * UDP multicast discovery: records the nodes it hears and, for a storage node,
 * announces this node every second. The client only listens.
 */
public final class Discovery {

    private static final Gson GSON = new Gson();
    private static final long INTERVAL_MS = 1000; // see docs/cerinte.md: 3 s target tolerates 2 lost HELLOs

    private final Hello self; // null = listen only (client)
    private final InetSocketAddress group;
    private final NetworkInterface netIf;
    private final Consumer<String> log;
    private final Map<String, Member> members = new ConcurrentHashMap<>();

    private Discovery(Hello self, InetSocketAddress group, NetworkInterface netIf, Consumer<String> log) {
        this.self = self;
        this.group = group;
        this.netIf = netIf;
        this.log = log;
    }

    /** Reads --group, --mport and the optional --if; self == null means listen only. */
    public static Discovery fromArgs(Args a, Hello self, Consumer<String> log) throws IOException {
        InetSocketAddress group = new InetSocketAddress(InetAddress.getByName(a.get("group", "230.0.0.1")),
                Integer.parseInt(a.get("mport", "4446")));
        String ifName = a.get("if");
        NetworkInterface netIf = ifName == null ? null : NetworkInterface.getByName(ifName);
        if (ifName != null && netIf == null) {
            throw new IllegalArgumentException("Interfata de retea inexistenta: " + ifName);
        }
        return new Discovery(self, group, netIf, log);
    }

    public void start() throws IOException {
        MulticastSocket socket = new MulticastSocket(group.getPort());
        socket.setTimeToLive(1);
        if (netIf != null) {
            socket.setNetworkInterface(netIf);
        }
        socket.joinGroup(group, netIf);
        log.accept("descoperire: grup " + group.getAddress().getHostAddress() + ":" + group.getPort()
                + (netIf != null ? ", interfata " + netIf.getName() : ""));

        if (self != null) {
            byte[] hello = GSON.toJson(self).getBytes(StandardCharsets.UTF_8);
            Executors.newSingleThreadScheduledExecutor().scheduleAtFixedRate(() -> {
                // an exception escaping here would silently cancel all future announcements
                try {
                    socket.send(new DatagramPacket(hello, hello.length, group));
                } catch (IOException e) {
                    log.accept("descoperire: trimitere HELLO esuata: " + e.getMessage());
                }
            }, 0, INTERVAL_MS, TimeUnit.MILLISECONDS);
        }

        Thread receiver = new Thread(() -> {
            try {
                receiveLoop(socket);
            } catch (IOException e) {
                log.accept("descoperire: receptia s-a oprit: " + e.getMessage());
            }
        }, "descoperire");
        receiver.setDaemon(true);
        receiver.start();
    }

    /** The nodes heard so far, without this node itself. */
    public Collection<Member> members() {
        return members.values();
    }

    /** A node that announced itself as coordinator, if one has been heard. */
    public Optional<Member> coordinator() {
        return members.values().stream().filter(Member::coordonator).findFirst();
    }

    private void receiveLoop(MulticastSocket socket) throws IOException {
        byte[] buffer = new byte[1500];
        while (true) {
            DatagramPacket p = new DatagramPacket(buffer, buffer.length);
            socket.receive(p);
            String json = new String(p.getData(), p.getOffset(), p.getLength(), StandardCharsets.UTF_8);
            Hello h;
            try {
                h = GSON.fromJson(json, Hello.class);
            } catch (JsonParseException e) {
                h = null;
            }
            if (h == null || !"HELLO".equals(h.tip()) || h.id() == null || h.id().isBlank()
                    || h.port() == null || h.port() < 1 || h.port() > 65535) {
                log.accept("descoperire: datagrama ignorata de la " + p.getAddress().getHostAddress());
                continue;
            }
            if (self != null && h.id().equals(self.id())) {
                continue; // multicast loopback delivers our own HELLO too
            }
            Member m = new Member(h.id(), p.getAddress(), h.port(), Boolean.TRUE.equals(h.coordonator()),
                    System.currentTimeMillis());
            if (members.put(m.id(), m) == null) {
                log.accept("nod nou descoperit: " + m + (m.coordonator() ? " (coordonator)" : ""));
            }
        }
    }
}
