package com.michael.wavedial;

import java.util.ArrayList;
import java.util.List;

/** Channel numbers, frequencies and how crowded each one is. No Android code, so it can be tested on a PC. */
final class Channels {
    static final int B24 = 2, B5 = 5, B6 = 6;

    /** A nearby network, reduced to the part of the air it uses. */
    static final class Signal {
        final int centerMhz, widthMhz, rssi;
        Signal(int centerMhz, int widthMhz, int rssi) {
            this.centerMhz = centerMhz; this.widthMhz = widthMhz; this.rssi = rssi;
        }
    }

    private Channels() {}

    static int[] list(int band) {
        if (band == B24) return new int[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13};
        if (band == B5) return new int[]{36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124,
                128, 132, 136, 140, 144, 149, 153, 157, 161, 165};
        int[] six = new int[59];
        for (int i = 0; i < six.length; i++) six[i] = 1 + i * 4;
        return six;
    }

    static int freq(int band, int ch) {
        if (band == B24) return ch == 14 ? 2484 : 2407 + ch * 5;
        if (band == B5) return 5000 + ch * 5;
        return 5950 + ch * 5;
    }

    /** Returns 2, 5, 6, or 0 when the frequency is not in a Wi-Fi band. */
    static int band(int mhz) {
        if (mhz >= 2412 && mhz <= 2484) return B24;
        if (mhz >= 5160 && mhz <= 5885) return B5;
        if (mhz >= 5955 && mhz <= 7115) return B6;
        return 0;
    }

    /** Returns the channel number, or -1 when no channel is centred on this frequency. */
    static int channel(int mhz) {
        int b = band(mhz);
        if (b == B24) return mhz == 2484 ? 14 : mhz <= 2472 && (mhz - 2407) % 5 == 0 ? (mhz - 2407) / 5 : -1;
        if (b == B5) return mhz % 5 == 0 ? (mhz - 5000) / 5 : -1;
        if (b == B6) return (mhz - 5950) % 5 == 0 ? (mhz - 5950) / 5 : -1;
        return -1;
    }

    static String bandName(int band) { return band == B24 ? "2.4 GHz" : band + " GHz"; }

    /** Radar-shared channels. Phones usually refuse to host on these. */
    static boolean radar(int mhz) { return mhz >= 5250 && mhz <= 5730; }

    /** How much interference a 20 MHz hotspot on this frequency would hear. 0 is silent. */
    static double crowding(int mhz, List<Signal> air) {
        double total = 0;
        for (Signal s : air) {
            double lo = Math.max(mhz - 10, s.centerMhz - s.widthMhz / 2.0);
            double hi = Math.min(mhz + 10, s.centerMhz + s.widthMhz / 2.0);
            if (hi > lo) total += (hi - lo) / 20 * Math.pow(10, (Math.max(s.rssi, -95) + 95) / 20.0);
        }
        return total;
    }

    /** The quietest channel phones are normally allowed to host on. Ties go to 1, 6 and 11 on 2.4 GHz. */
    static int quietest(int band, List<Signal> air) {
        List<Integer> candidates = new ArrayList<>();
        if (band == B24) { candidates.add(1); candidates.add(6); candidates.add(11); }
        else for (int c : list(band)) if (!radar(freq(band, c)) && c != 165) candidates.add(c);
        int best = candidates.get(0);
        double low = Double.MAX_VALUE;
        for (int c : candidates) {
            double v = crowding(freq(band, c), air);
            if (v < low) { low = v; best = c; }
        }
        return best;
    }
}
