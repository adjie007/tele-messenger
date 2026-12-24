package org.thunderdog.challegram.voip;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.FileReader;

/** Tells which phones get lighter video in calls. */
public final class VideoPerformance {
  // Entry level chips, e.g. Unisoc SC9863A (1.8 GHz)
  private static final long LOW_END_MAX_FREQ_KHZ = 2_000_000;

  private static Boolean isLowEnd;

  private VideoPerformance () { }

  public static synchronized boolean isLowEnd (Context context) {
    if (isLowEnd == null) {
      ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
      long maxFreq = maxCpuFreqKhz();
      isLowEnd = (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT && am.isLowRamDevice()) ||(maxFreq > 0 && maxFreq <= LOW_END_MAX_FREQ_KHZ);
    }
    return isLowEnd;
  }

  // Fastest core of the phone, or 0 when it can't be read
  private static long maxCpuFreqKhz () {
    long result = 0;
    int count = Runtime.getRuntime().availableProcessors();
    for (int i = 0; i < count; i++) {
      try (BufferedReader reader = new BufferedReader(new FileReader("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq"))) {
        result = Math.max(result, Long.parseLong(reader.readLine().trim()));
      } catch (Throwable ignored) { }
    }
    return result;
  }
}
