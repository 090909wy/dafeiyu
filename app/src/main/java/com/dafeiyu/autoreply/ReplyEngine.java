package com.dafeiyu.autoreply;

import android.app.Notification;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/** 收到消息 -> 生成回复 -> 发出去 */
public final class ReplyEngine {
    private static final String TAG = "Dafeiyu";
    private static ReplyEngine inst;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<String[]> history = new ArrayList<>();

    private long lastHandledAt = 0;
    private String lastIncoming = "";

    public static volatile String lastLog = "还没动作";
    public static volatile int handledCount = 0;

    private ReplyEngine(Context c) {
        this.ctx = c.getApplicationContext();
    }

    public static synchronized ReplyEngine get(Context c) {
        if (inst == null) {
            inst = new ReplyEngine(c);
        }
        return inst;
    }

    public static ReplyEngine peek() {
        return inst;
    }

    /** 发送者是否是我们盯的人 */
    private boolean matchesTarget(String sender) {
        String t = Prefs.target(ctx).replace(" ", "");
        if (sender == null || sender.isEmpty()) return false;
        if (t.isEmpty() || t.equals("*")) return true;   // 留空 = 谁发都回
        String s = sender.replace(" ", "");
        if (s.contains(t)) return true;
        for (String part : t.split(",")) {
            String p = part.trim();
            if (!p.isEmpty() && s.contains(p)) return true;
        }
        return false;
    }

    public void onMessage(String sender, String text, Notification n) {
        if (!Prefs.enabled(ctx)) return;
        if (!Prefs.configured(ctx)) {
            lastLog = "未配置 API，忽略消息";
            return;
        }
        if (!matchesTarget(sender)) {
            Debug.add("跳过（不在盯的人里）：" + sender);
            return;
        }
        Debug.add("匹配到 [" + sender + "] " + text);
        if (text == null || text.trim().isEmpty()) return;

        String msg = text.trim();
        long now = System.currentTimeMillis();
        if (msg.equals(lastIncoming) && now - lastHandledAt < 20000) {
            return; // QQ 同一条消息可能发两次通知
        }
        int cd = Prefs.cooldown(ctx) * 1000;
        if (now - lastHandledAt < cd) {
            lastLog = "冷却中，跳过：" + msg;
            return;
        }
        lastIncoming = msg;
        lastHandledAt = now;

        final String incoming = msg;
        new Thread(() -> {
            List<String[]> hist;
            synchronized (history) {
                hist = new ArrayList<>(history);
            }
            String reply = Api.chat(ctx, incoming, hist);
            main.post(() -> {
                if (reply == null) {
                    lastLog = "生成失败：" + Api.lastError;
                    return;
                }
                synchronized (history) {
                    history.add(new String[]{incoming, reply});
                    int limit = Math.max(1, Prefs.historyLimit(ctx));
                    while (history.size() > limit) {
                        history.remove(0);
                    }
                }
                deliver(n, reply);
            });
        }, "dafeiyu-gen").start();
    }

    private void deliver(Notification n, String reply) {
        if (tryRemoteInput(n, reply)) {
            handledCount++;
            lastLog = "已回复（通知直回）：" + reply;
            Log.i(TAG, lastLog);
            return;
        }
        String uin = firstTargetNumber();
        if (uin != null && ReplyAccessibility.sendTo(uin, reply)) {
            handledCount++;
            lastLog = "已回复（按号码打开会话）：" + reply;
            Log.i(TAG, lastLog);
            return;
        }
        if (n != null && ReplyAccessibility.sendViaPending(n.contentIntent, reply)) {
            handledCount++;
            lastLog = "已回复（从通知唤起会话）：" + reply;
            Log.i(TAG, lastLog);
            return;
        }
        handledCount++;
        lastLog = "生成好了但没发出去（通知不能直回、无障碍没开）：" + reply;
        Log.w(TAG, lastLog);
    }

    private String firstTargetNumber() {
        String t = Prefs.target(ctx);
        for (String part : t.split(",")) {
            String p = part.trim();
            if (p.matches("\\d{5,12}")) return p;
        }
        return null;
    }

    /** 用通知里的「快捷回复」直接把文字塞进去，最省事也最稳 */
    private boolean tryRemoteInput(Notification n, String reply) {
        if (n == null || n.actions == null) return false;
        for (Notification.Action a : n.actions) {
            RemoteInput[] inputs;
            try {
                inputs = a.getRemoteInputs();
            } catch (Throwable t) {
                continue;
            }
            if (inputs == null || inputs.length == 0) continue;
            try {
                Bundle results = new Bundle();
                for (RemoteInput ri : inputs) {
                    results.putCharSequence(ri.getResultKey(), reply);
                }
                Intent intent = new Intent();
                RemoteInput.addResultsToIntent(inputs, intent, results);
                a.actionIntent.send(ctx, 0, intent);
                return true;
            } catch (Throwable e) {
                Log.w(TAG, "remote input failed", e);
            }
        }
        return false;
    }

    public void clearHistory() {
        synchronized (history) {
            history.clear();
        }
    }
}
