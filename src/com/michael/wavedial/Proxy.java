package com.michael.wavedial;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small HTTP/HTTPS proxy, used to share internet when the phone has no root access. */
final class Proxy {
    private final ServerSocket server = new ServerSocket();
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();

    Proxy(InetAddress address, int port) throws IOException {
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(address, port));
        pool.execute(() -> {
            while (!server.isClosed()) {
                try {
                    Socket c = server.accept();
                    pool.execute(() -> serve(c));
                } catch (Exception e) {
                    if (server.isClosed()) return;
                }
            }
        });
    }

    int port() { return server.getLocalPort(); }

    void stop() {
        try { server.close(); } catch (IOException ignored) { }
        for (Socket s : open) close(s);
        pool.shutdownNow();
    }

    private void serve(Socket client) {
        Socket up = null;
        open.add(client);
        try {
            client.setSoTimeout(30000);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            String head = readHead(in);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            String[] req = lines[0].split(" ");
            if (req.length != 3) { reply(out, "400 Bad Request"); return; }
            boolean tunnel = req[0].equals("CONNECT");
            String host; int port; String path = null;
            if (tunnel) {
                int colon = req[1].lastIndexOf(':');
                host = req[1].substring(0, colon);
                port = Integer.parseInt(req[1].substring(colon + 1));
            } else {
                URI u = URI.create(req[1]);
                host = u.getHost();
                if (host == null) { reply(out, "400 Bad Request"); return; }
                port = u.getPort() < 0 ? 80 : u.getPort();
                path = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath())
                        + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
            }
            if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
            up = new Socket();
            open.add(up);
            try {
                InetAddress target = InetAddress.getByName(host);
                // Hotspot guests get the internet, not services running inside the phone.
                if (target.isLoopbackAddress() || target.isAnyLocalAddress()) { reply(out, "403 Forbidden"); return; }
                up.connect(new InetSocketAddress(target, port), 15000);
            } catch (IOException e) { reply(out, "502 Bad Gateway"); return; }
            if (tunnel) {
                reply(out, "200 Connection established");
            } else {
                StringBuilder sb = new StringBuilder(req[0] + " " + path + " HTTP/1.1\r\n");
                for (int i = 1; i < lines.length; i++) {
                    String l = lines[i].toLowerCase();
                    if (!l.startsWith("proxy-") && !l.startsWith("connection:")) sb.append(lines[i]).append("\r\n");
                }
                sb.append("Connection: close\r\n\r\n");
                up.getOutputStream().write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
            }
            client.setSoTimeout(0);
            final Socket u = up;
            pool.execute(() -> pipe(client, u));
            pipe(u, client);
        } catch (Exception ignored) {
        } finally {
            close(client);
            if (up != null) close(up);
        }
    }

    private static String readHead(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int c; sb.length() < 65536 && (c = in.read()) >= 0; ) {
            sb.append((char) c);
            int n = sb.length();
            if (c == '\n' && n >= 4 && sb.charAt(n - 2) == '\r' && sb.charAt(n - 3) == '\n') return sb.toString();
        }
        return null;
    }

    private static void reply(OutputStream out, String status) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private static void pipe(Socket from, Socket to) {
        byte[] b = new byte[32768];
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            for (int n; (n = in.read(b)) >= 0; ) { out.write(b, 0, n); out.flush(); }
            to.shutdownOutput();
        } catch (IOException ignored) { }
    }

    private void close(Socket s) {
        open.remove(s);
        try { s.close(); } catch (IOException ignored) { }
    }
}
