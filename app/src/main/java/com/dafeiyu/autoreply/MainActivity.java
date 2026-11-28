package com.dafeiyu.autoreply;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private CheckBox onOff;
    private EditText baseUrl, apiKey, model, target, persona, cooldown;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        load();
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        ll.setPadding(p, p, p, p);
        sv.addView(ll);

        onOff = new CheckBox(this);
        onOff.setText("开启自动回复");
        ll.addView(onOff, full());

        baseUrl = addField(ll, "接口地址（base_url）", "https://api.xxx.com/v1", false);
        apiKey = addField(ll, "API Key", "sk-...", false);
        model = addField(ll, "模型名", "gpt-4o-mini", false);
        target = addField(ll, "盯着谁（QQ号或昵称，多个用英文逗号；留空 = 谁发都回）", "1064982365", false);
        cooldown = addField(ll, "冷却秒数（同一人多久内只回一次）", "8", false);
        persona = addField(ll, "人设提示词", Prefs.persona(this), true);

        Button save = new Button(this);
        save.setText("保存");
        save.setOnClickListener(v -> {
            save();
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
            refreshStatus();
        });
        ll.addView(save, full());

        Button notifyPerm = new Button(this);
        notifyPerm.setText("① 打开通知使用权");
        notifyPerm.setOnClickListener(v -> open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        ll.addView(notifyPerm, full());

        Button accessPerm = new Button(this);
        accessPerm.setText("② 打开无障碍（备用发送通道）");
        accessPerm.setOnClickListener(v -> open(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        ll.addView(accessPerm, full());

        Button test = new Button(this);
        test.setText("③ 测试生成一次");
        test.setOnClickListener(v -> testApi());
        ll.addView(test, full());

        status = new TextView(this);
        status.setTextSize(13);
        status.setPadding(0, dp(12), 0, 0);
        ll.addView(status, full());

        setContentView(sv);
    }

    private LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private EditText addField(LinearLayout parent, String label, String hint, boolean multiline) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13);
        tv.setPadding(0, dp(10), 0, 0);
        parent.addView(tv, full());

        EditText et = new EditText(this);
        et.setHint(hint);
        et.setTextSize(14);
        if (multiline) {
            et.setSingleLine(false);
            et.setMinLines(3);
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        }
        parent.addView(et, full());
        return et;
    }

    private void load() {
        onOff.setChecked(Prefs.enabled(this));
        baseUrl.setText(Prefs.str(this, Prefs.K_BASE_URL, ""));
        apiKey.setText(Prefs.str(this, Prefs.K_API_KEY, ""));
        model.setText(Prefs.str(this, Prefs.K_MODEL, ""));
        target.setText(Prefs.target(this));
        persona.setText(Prefs.persona(this));
        cooldown.setText(String.valueOf(Prefs.cooldown(this)));
        refreshStatus();
    }

    private void save() {
        int cd;
        try {
            cd = Integer.parseInt(cooldown.getText().toString().trim());
        } catch (Throwable t) {
            cd = 8;
        }
        Prefs.sp(this).edit()
                .putBoolean(Prefs.K_ENABLED, onOff.isChecked())
                .putString(Prefs.K_BASE_URL, baseUrl.getText().toString().trim())
                .putString(Prefs.K_API_KEY, apiKey.getText().toString().trim())
                .putString(Prefs.K_MODEL, model.getText().toString().trim())
                .putString(Prefs.K_TARGET, target.getText().toString().trim())
                .putString(Prefs.K_PERSONA, persona.getText().toString().trim())
                .putInt(Prefs.K_COOLDOWN, Math.max(0, cd))
                .commit();
    }

    private void open(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Throwable e) {
            Toast.makeText(this, "打不开这个设置页，手动去系统设置里找", Toast.LENGTH_LONG).show();
        }
    }

    private void testApi() {
        save();
        status.setText("请求中…");
        new Thread(() -> {
            final String r = Api.chat(this, "在吗", Api.newHistory());
            runOnUiThread(() -> {
                if (r == null) {
                    Debug.add("测试失败：" + Api.lastError);
                } else {
                    Debug.add("测试通过：" + r);
                }
                refreshStatus();
            });
        }).start();
    }

    private void refreshStatus() {
        StringBuilder sb = new StringBuilder();
        sb.append("通知监听：").append(notifyGranted() ? "已授权" : "未授权").append('\n');
        sb.append("无障碍：").append(ReplyAccessibility.alive() ? "运行中" : "没开（只影响备用发送）").append('\n');
        sb.append("开关：").append(Prefs.enabled(this) ? "开" : "关").append('\n');
        sb.append("已回条数：").append(ReplyEngine.handledCount).append('\n');
        sb.append("最近：").append(ReplyEngine.lastLog).append('\n');
        if (!Api.lastError.isEmpty()) {
            sb.append("上次错误：").append(Api.lastError).append('\n');
        }
        sb.append("—— 收到的 QQ 通知 ——\n").append(Debug.tail(8));
        status.setText(sb.toString());
    }

    private final android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshStatus();
            ticker.postDelayed(this, 2000);
        }
    };

    private boolean notifyGranted() {
        try {
            String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return flat != null && flat.contains(getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        ticker.removeCallbacks(tick);
        ticker.postDelayed(tick, 2000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ticker.removeCallbacks(tick);
    }
}
