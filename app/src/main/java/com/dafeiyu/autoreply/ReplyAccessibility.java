package com.dafeiyu.autoreply;

import android.accessibilityservice.AccessibilityService;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/** 备用通道：打开 QQ 会话，把字填进输入框，点发送 */
public class ReplyAccessibility extends AccessibilityService {
    private static final String TAG = "Dafeiyu";
    private static volatile ReplyAccessibility inst;

    private final Handler main = new Handler(Looper.getMainLooper());
    private String pendingText;
    private int attempt;

    public static boolean sendTo(String uin, String text) {
        ReplyAccessibility s = inst;
        if (s == null) return false;
        s.begin(uin, text);
        return true;
    }

    /** 通过通知的 contentIntent 直接唤起那个会话再用无障碍发，不需要知道 QQ 号 */
    public static boolean sendViaPending(PendingIntent pi, String text) {
        ReplyAccessibility s = inst;
        if (s == null || pi == null) return false;
        s.beginPending(pi, text);
        return true;
    }

    public static boolean alive() {
        return inst != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        inst = this;
        Log.i(TAG, "无障碍服务已连接");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        inst = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        inst = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 主动轮询已够用
    }

    @Override
    public void onInterrupt() {
    }

    private void begin(String uin, String text) {
        pendingText = text;
        attempt = 0;
        openChat(uin);
    }

    private void beginPending(PendingIntent pi, String text) {
        pendingText = text;
        attempt = 0;
        try {
            pi.send(getApplicationContext(), 0, null);
            Log.i(TAG, "已唤起 QQ 会话");
        } catch (Throwable e) {
            Log.w(TAG, "唤起会话失败", e);
            ReplyEngine.lastLog = "唤起会话失败：" + e;
            pendingText = null;
            return;
        }
        main.postDelayed(this::tryFill, 1600);
    }

    private void openChat(String uin) {
        try {
            Uri uri = Uri.parse("mqq://im/chat?chat_type=wpa&uin=" + uin + "&version=1&src_type=web");
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            getApplicationContext().startActivity(i);
        } catch (Throwable e) {
            Log.w(TAG, "打开 QQ 会话失败", e);
        }
        main.postDelayed(this::tryFill, 1300);
    }

    private void tryFill() {
        if (pendingText == null) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo edit = findEditable(root);
        if (edit == null) {
            if (attempt++ < 10) {
                main.postDelayed(this::tryFill, 600);
            } else {
                pendingText = null;
                ReplyEngine.lastLog = "无障碍找不到输入框，放弃发送";
            }
            return;
        }
        try {
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pendingText);
            boolean ok = edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            if (!ok) {
                edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            }
            Log.i(TAG, "填字结果=" + ok);
        } catch (Throwable e) {
            Log.w(TAG, "填字失败", e);
        }
        main.postDelayed(this::clickSend, 400);
    }

    private void clickSend() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo send = findSend(root);
        if (send != null && send.isClickable()) {
            send.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            Log.i(TAG, "已点发送");
        } else {
            ReplyEngine.lastLog = "填了字但没找到发送按钮";
        }
        pendingText = null;
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        try {
            CharSequence cls = node.getClassName();
            if (cls != null && cls.toString().contains("EditText") && node.isEditable()) {
                return node;
            }
            int n = node.getChildCount();
            for (int i = 0; i < n; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child == null) continue;
                AccessibilityNodeInfo found = findEditable(child);
                if (found != null) return found;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private AccessibilityNodeInfo findSend(AccessibilityNodeInfo node) {
        if (node == null) return null;
        try {
            CharSequence t = node.getText();
            CharSequence d = node.getContentDescription();
            String s = t == null ? "" : t.toString().trim();
            String ds = d == null ? "" : d.toString().trim();
            String id = node.getViewIdResourceName();
            boolean byText = s.equals("发送") || ds.equals("发送") || ds.contains("发送");
            boolean byId = id != null && (id.endsWith(":id/send_btn") || id.endsWith(":id/btn_send"));
            if ((byText || byId) && node.isClickable()) {
                return node;
            }
            int n = node.getChildCount();
            for (int i = 0; i < n; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child == null) continue;
                AccessibilityNodeInfo found = findSend(child);
                if (found != null) return found;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
