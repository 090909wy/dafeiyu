package com.dafeiyu.autoreply;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** 极简滚动日志，给主界面看"到底收到了什么" */
public final class Debug {
    private static final ArrayDeque<String> lines = new ArrayDeque<>();

    public static void add(String s) {
        String t = new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date());
        synchronized (lines) {
            lines.addFirst(t + " " + s);
            while (lines.size() > 40) lines.removeLast();
        }
    }

    public static String tail(int n) {
        StringBuilder sb = new StringBuilder();
        synchronized (lines) {
            int i = 0;
            for (String s : lines) {
                if (i++ >= n) break;
                sb.append(s).append('\n');
            }
        }
        return sb.toString();
    }
}
