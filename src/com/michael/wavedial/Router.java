package com.michael.wavedial;

/** Builds the root scripts that pass the phone's internet to hotspot devices. */
final class Router {
    private static final String DNS = "1.1.1.1";

    private Router() {}

    static final String CLEAN =
            "for p in 9900 9901; do while ip rule del pref $p 2>/dev/null; do :; done; done\n"
            + drop("filter", "FORWARD", "wavedial_fwd")
            + drop("nat", "POSTROUTING", "wavedial_post")
            + drop("nat", "PREROUTING", "wavedial_pre")
            + drop("mangle", "FORWARD", "wavedial_mss")
            + "true\n";

    private static String drop(String table, String parent, String chain) {
        String t = "iptables -w -t " + table + " ";
        return "while " + t + "-D " + parent + " -j " + chain + " 2>/dev/null; do :; done\n"
                + t + "-F " + chain + " 2>/dev/null\n" + t + "-X " + chain + " 2>/dev/null\n";
    }

    /** Interface names come from the system but still end up in a root shell, so check them. */
    static boolean safe(String iface) { return iface != null && iface.matches("[A-Za-z0-9_.-]{1,15}"); }

    static String subnet(String ip) { return ip.substring(0, ip.lastIndexOf('.')) + ".0/24"; }

    static String share(String hotspot, String ip, String upstream) {
        if (!safe(hotspot) || !safe(upstream) || !ip.matches("\\d{1,3}(\\.\\d{1,3}){3}"))
            throw new IllegalArgumentException("bad interface");
        String net = subnet(ip), f = "iptables -w ", n = "iptables -w -t nat ", m = "iptables -w -t mangle ";
        return CLEAN + "set -e\n"
                + "echo 1 > /proc/sys/net/ipv4/ip_forward\n"
                + "ip rule add to " + net + " lookup local_network pref 9900\n"
                + "ip rule add iif " + hotspot + " lookup " + upstream + " pref 9901\n"
                + f + "-N wavedial_fwd\n"
                + f + "-A wavedial_fwd -i " + hotspot + " -j ACCEPT\n"
                + f + "-A wavedial_fwd -o " + hotspot + " -m state --state RELATED,ESTABLISHED -j ACCEPT\n"
                + f + "-I FORWARD -j wavedial_fwd\n"
                + n + "-N wavedial_post\n"
                + n + "-A wavedial_post -s " + net + " ! -d " + net + " -j MASQUERADE\n"
                + n + "-I POSTROUTING -j wavedial_post\n"
                + n + "-N wavedial_pre\n"
                + n + "-A wavedial_pre -i " + hotspot + " -p udp --dport 53 -j DNAT --to-destination " + DNS + "\n"
                + n + "-A wavedial_pre -i " + hotspot + " -p tcp --dport 53 -j DNAT --to-destination " + DNS + "\n"
                + n + "-I PREROUTING -j wavedial_pre\n"
                + "set +e\n"
                + "(" + m + "-N wavedial_mss && " + m + "-A wavedial_mss -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu && "
                + m + "-I FORWARD -j wavedial_mss) 2>/dev/null\n"
                + "true\n";
    }
}
