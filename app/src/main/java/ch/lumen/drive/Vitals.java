package ch.lumen.drive;

import android.app.ActivityManager;
import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** CPU-Last, Speicher und Temperatur der Head Unit. Werte, die das System sperrt, sind -1. */
final class Vitals {
    int cpu = -1;     // %
    int ram = -1;     // % belegt
    int tempC = -1;

    private long prevIdle = -1, prevTotal = -1;
    private final ActivityManager am;

    Vitals(Context c) {
        am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
    }

    /** Hintergrund-Thread, etwa alle 3 s. */
    void sample() {
        cpu = readCpuStat();
        if (cpu < 0) cpu = readCpuFreq();
        try {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            if (mi.totalMem > 0) ram = (int) (100 - mi.availMem * 100 / mi.totalMem);
        } catch (Throwable ignored) {
        }
        tempC = readTemp();
    }

    /** /proc/stat ist ab Android 8 für Apps meist gesperrt – dann Taktfrequenz als Ersatz. */
    private int readCpuStat() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/stat"))) {
            String[] p = r.readLine().trim().split("\\s+");
            long idle = Long.parseLong(p[4]) + Long.parseLong(p[5]);
            long total = 0;
            for (int i = 1; i < p.length && i <= 8; i++) total += Long.parseLong(p[i]);
            int out = -1;
            if (prevTotal > 0 && total > prevTotal) {
                out = (int) (100 - (idle - prevIdle) * 100 / (total - prevTotal));
            }
            prevIdle = idle;
            prevTotal = total;
            return out < 0 ? (prevTotal > 0 ? cpu : -1) : Math.max(0, Math.min(100, out));
        } catch (Throwable t) {
            return -1;
        }
    }

    private int readCpuFreq() {
        long cur = 0, max = 0;
        for (int i = 0; i < 16; i++) {
            long c = readLong("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq");
            long m = readLong("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            if (c <= 0 || m <= 0) continue;
            cur += c;
            max += m;
        }
        return max > 0 ? (int) (cur * 100 / max) : -1;
    }

    private int readTemp() {
        int best = -1;
        for (int i = 0; i < 12; i++) {
            File f = new File("/sys/class/thermal/thermal_zone" + i + "/temp");
            if (!f.exists()) continue;
            long v = readLong(f.getPath());
            if (v <= 0) continue;
            int c = (int) (v > 1000 ? v / 1000 : v);
            if (c > 5 && c < 130 && c > best) best = c;
        }
        return best;
    }

    private static long readLong(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            return Long.parseLong(r.readLine().trim());
        } catch (Throwable t) {
            return -1;
        }
    }
}
