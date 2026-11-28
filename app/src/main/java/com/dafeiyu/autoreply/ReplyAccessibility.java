package com.dafeiyu.autoreply;

import android.accessibilityservice.AccessibilityService;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.accessibilityservice.GestureDescription;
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
        trySend(0);
    }

    /** 多通道找发送按钮：节点 -> 输入法回车 -> 坐标点击 */
    private void trySend(int round) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo send = findSend(root);
        if (send != null) {
            AccessibilityNodeInfo target = upToClickable(send);
            if (target != null) {
                target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                Debug.add("发送成功（点按钮 " + safeId(target) + "）");
                pendingText = null;
                return;
            }
        }
        if (round < 6) {
            main.postDelayed(() -> trySend(round + 1), 400);
            return;
        }
        // 2) 输入法回车（QQ 输入框的回车就是发送）
        AccessibilityNodeInfo edit = findEditable(root);
        if (edit != null) {
            boolean ok = Build.VERSION.SDK_INT >= 30
                    && edit.performAction(android.R.id.accessibilityActionImeEnter);
            if (ok) {
                Debug.add("发送成功（输入法回车）");
                pendingText = null;
                return;
            }
        }
        // 3) 坐标兜底：点输入框右边那块
        if (edit != null) {
            Rect r = new Rect();
            edit.getBoundsInScreen(r);
            int sw = getResources().getDisplayMetrics().widthPixels;
            int d = Math.round(getResources().getDisplayMetrics().density);
            float x = sw - 30 * d;
            float y = r.centerY();
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x, y);
            GestureDescription.Builder b = new GestureDescription.Builder();
            b.addStroke(new GestureDescription.StrokeDescription(path, 0, 80));
            boolean ok = dispatchGesture(b.build(), null, null);
            Debug.add("发送兜底（坐标点 " + (int) x + "," + (int) y + " 结果=" + ok + "）");
            ReplyEngine.lastLog = ok ? "已尝试坐标点发送" : "几种方法都没发出";
        } else {
            Debug.add("找不到输入框，放弃");
            ReplyEngine.lastLog = "找不到输入框，放弃发送";
        }
        pendingText = null;
    }

    private String safeId(AccessibilityNodeInfo n) {
        try {
            String id = n.getViewIdResourceName();
            return id == null ? "?" : id.substring(id.lastIndexOf('/') + 1);
        } catch (Throwable t) {
            return "?";
        }
    }

    private AccessibilityNodeInfo upToClickable(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 6 && cur != null; i++) {
            if (cur.isClickable()) return cur;
            cur = cur.getParent();
        }
        return null;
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
            String lid = id == null ? "" : id.toLowerCase();
            boolean byText = s.equals("发送") || ds.contains("发送")
                    || s.equalsIgnoreCase("send") || ds.equalsIgnoreCase("send");
            boolean byId = lid.endsWith(":id/send_btn") || lid.endsWith(":id/btn_send")
                    || lid.endsWith(":id/sendbutton") || lid.contains("send");
            if (byText || byId) {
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
