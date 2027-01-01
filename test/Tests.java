package com.michael.wavedial;

import java.io.*;
import java.net.*;
import java.util.*;

public class Tests {
    static void eq(Object want, Object got) { if (!want.equals(got)) throw new AssertionError("wanted " + want + " got " + got); }
    public static void main(String[] a) throws Exception {
        eq(2412, Channels.freq(2, 1)); eq(5180, Channels.freq(5, 36)); eq(5955, Channels.freq(6, 1)); eq(7115, Channels.freq(6, 233));
        for (int b : new int[]{2, 5, 6}) for (int c : Channels.list(b)) { eq(c, Channels.channel(Channels.freq(b, c))); eq(b, Channels.band(Channels.freq(b, c))); }
        eq(-1, Channels.channel(2415)); eq(0, Channels.band(3000)); eq(-1, Channels.channel(2477));
        eq(true, Channels.radar(5260)); eq(true, Channels.radar(5720)); eq(false, Channels.radar(5240)); eq(false, Channels.radar(5745));
        List<Channels.Signal> air = new ArrayList<>();
        air.add(new Channels.Signal(2412, 20, -40)); air.add(new Channels.Signal(2437, 20, -50)); eq(11, Channels.quietest(2, air));
        air.add(new Channels.Signal(5210, 80, -50)); eq(149, Channels.quietest(5, air));
        eq(0.0, Channels.crowding(2462, air));
        eq("'a'\\''b'", Shell.quote("a'b"));
        eq("192.168.49.0/24", Router.subnet("192.168.49.1"));
        try { Router.share("x;reboot", "1.2.3.4", "wlan0"); throw new AssertionError(); } catch (IllegalArgumentException ok) { }
        // Proxy: loopback targets must be refused, and a real site must work both ways.
        Proxy p = new Proxy(InetAddress.getLoopbackAddress(), 0);
        java.net.Proxy via = new java.net.Proxy(java.net.Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", p.port()));
        for (String u : new String[]{"http://example.com/", "https://example.com/"}) {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection(via);
            eq(200, c.getResponseCode());
            eq(true, new String(c.getInputStream().readAllBytes()).contains("Example Domain"));
        }
        try (Socket s = new Socket("127.0.0.1", p.port())) {
            s.getOutputStream().write("CONNECT 127.0.0.1:80 HTTP/1.1\r\n\r\n".getBytes());
            eq(true, new BufferedReader(new InputStreamReader(s.getInputStream())).readLine().contains("403"));
        }
        p.stop();
        System.out.println("All tests passed");
    }
}
