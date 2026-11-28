package com.dafeiyu.autoreply;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

/** 盯 QQ 的通知，拿到新消息 */
public class QqNotifyListener extends NotificationListenerService {
    private static final String TAG = "Dafeiyu";
    private static final String QQ = "com.tencent.mobileqq";

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        try {
            String pkg = sbn.getPackageName();
            if (!QQ.equals(pkg)) return;

            Notification n = sbn.getNotification();
            if (n == null) return;
            Bundle ex = n.extras;
            if (ex == null) return;

            CharSequence titleCs = ex.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence textCs = ex.getCharSequence(Notification.EXTRA_TEXT);
            String title = titleCs == null ? "" : titleCs.toString().trim();
            String text = textCs == null ? "" : textCs.toString().trim();

            if (text.isEmpty()) {
                CharSequence[] lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
                if (lines != null && lines.length > 0) {
                    text = lines[lines.length - 1].toString().trim();
                }
            }
            if (text.isEmpty()) return;

            String sender = title;
            String body = text;

            // 群消息形如「昵称: 内容」；私聊也可能带前缀
            int idx = text.indexOf(": ");
            if (idx < 0) idx = text.indexOf("：");
            if (idx > 0 && idx < 32) {
                sender = text.substring(0, idx).trim();
                body = text.substring(idx + 1).trim();
            }

            if (body.isEmpty()) return;
            if (body.contains("条新消息") || body.contains("收到一条新消息")) return;

            Debug.add("QQ通知 title=" + cut(title) + " | text=" + cut(text));
            Log.i(TAG, "通知消息 sender=" + sender + " body=" + body);
            ReplyEngine.get(this).onMessage(sender, body, n);
        } catch (Throwable e) {
            Log.w(TAG, "onNotificationPosted error", e);
        }
    }

    private static String cut(String s) {
        if (s == null) return "";
        s = s.replace("\n", " ");
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    @Override
    public void onListenerConnected() {
        Debug.add("通知监听已连接");
        Log.i(TAG, "通知监听已连接");
    }

    @Override
    public void onListenerDisconnected() {
        Debug.add("通知监听断开");
        Log.w(TAG, "通知监听断开");
    }
}
