/*
 * 占星骰子 AstroDice — 设备信息探测
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;

public class DeviceProfiler {

    public static class Profile {
        public long totalRamBytes;
        public long availRamBytes;
        public int cpuCores;
        public int maxFreqKhz;
        public String abi;
        public String tier;
    }

    public static Profile profile(Context context) {
        Context ctx = context.getApplicationContext();
        Profile p = new Profile();

        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        if (am != null) {
            am.getMemoryInfo(mem);
            p.totalRamBytes = mem.totalMem;
            p.availRamBytes = mem.availMem;
        }

        p.cpuCores = Runtime.getRuntime().availableProcessors();
        p.maxFreqKhz = readMaxCpuFreqKhz();
        p.abi = readAbi();
        p.tier = computeTier(p);
        return p;
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        char unit = "KMGTPE".charAt(exp - 1);
        return String.format(java.util.Locale.US, "%.1f %sB", bytes / Math.pow(1024, exp), unit);
    }

    private static String readAbi() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : Build.CPU_ABI;
        }
        return Build.CPU_ABI;
    }

    private static int readMaxCpuFreqKhz() {
        int max = 0;
        for (int i = 0; i < 16; i++) {
            File f = new File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            if (!f.exists()) continue;
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line = br.readLine();
                if (line != null) {
                    int freq = Integer.parseInt(line.trim());
                    if (freq > max) max = freq;
                }
            } catch (IOException | NumberFormatException ignored) {
            }
        }
        return max;
    }

    private static String computeTier(Profile p) {
        long totalGb = p.totalRamBytes / (1024L * 1024L * 1024L);
        if (totalGb < 2 || p.maxFreqKhz < 1500 || p.cpuCores <= 4) return "LOW";
        if (totalGb < 6 || p.maxFreqKhz < 2200) return "MID";
        return "HIGH";
    }
}
