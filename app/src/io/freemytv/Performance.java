package io.freemytv;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Debug;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The drawer's Performance card: memory from Android; the processor's use through the TV's ADB (apps can't read
 * /proc/stat since Android 8). Sampled off the main thread, only while the drawer is open.
 */
final class Performance {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    /** The last sample; null before the first. */
    static volatile Sample last;
    private static volatile boolean busy;

    static final class Sample {
        String used, free, app, cpu;
        float memory, processor = -1;   // 0 to 1; -1 when the processor can't be read
    }

    static void sample(Context context, Runnable done) {
        if (busy) return;
        busy = true;
        Context c = context.getApplicationContext();
        IO.execute(() -> {
            try {
                Sample s = new Sample();
                ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(m);
                long used = m.totalMem - m.availMem;
                s.memory = m.totalMem > 0 ? (float) used / m.totalMem : 0;
                s.used = gigabytes(used) + " / " + gigabytes(m.totalMem);
                s.free = (m.availMem >> 20) + " MB";
                s.app = (Debug.getPss() >> 10) + " MB";
                s.processor = processor(c);
                s.cpu = s.processor < 0 ? "—" : Math.round(s.processor * 100) + "%";
                last = s;
                done.run();
            } catch (RuntimeException e) {   // a crash here would count against the home screen
                AppLog.w("performance: " + e.getClass().getSimpleName());
            } finally {
                busy = false;
            }
        });
    }

    private static String gigabytes(long bytes) {
        return String.format(Ui.locale(), "%.1f GB", bytes / (double) (1L << 30));
    }

    /** Over half a second; -1 without ADB (Original mode never asked for it). */
    private static float processor(Context c) {
        if (!HomeMode.state(c).optBoolean("adbAuthorized")) return -1;
        try (Adb adb = Adb.connect(c, 3000, null)) {
            String[] lines = adb.shell("head -n 1 /proc/stat; sleep 0.5; head -n 1 /proc/stat").trim().split("\n");
            if (lines.length < 2) return -1;
            long[] a = times(lines[0]), b = times(lines[1]);
            long total = b[0] - a[0], idle = b[1] - a[1];
            return total <= 0 ? -1 : Math.max(0, Math.min(1, 1 - (float) idle / total));
        } catch (java.io.IOException | NumberFormatException e) {
            return -1;
        }
    }

    /** "cpu user nice system idle iowait irq softirq steal": the total, and the idle part. */
    private static long[] times(String line) {
        String[] f = line.trim().split("\\s+");
        long total = 0, idle = 0;
        for (int i = 1; i < f.length && i <= 8; i++) {
            long v = Long.parseLong(f[i]);
            total += v;
            if (i == 4 || i == 5) idle += v;
        }
        return new long[] {total, idle};
    }
}
