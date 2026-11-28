package com.dafeiyu.autoreply;

import android.content.Context;
import android.content.SharedPreferences;

/** 配置读写 */
public final class Prefs {
    private static final String NAME = "dafeiyu";

    public static final String K_ENABLED = "enabled";
    public static final String K_BASE_URL = "base_url";
    public static final String K_API_KEY = "api_key";
    public static final String K_MODEL = "model";
    public static final String K_TARGET = "target";
    public static final String K_PERSONA = "persona";
    public static final String K_COOLDOWN = "cooldown";
    public static final String K_LIMIT = "limit";

    private Prefs() {
    }

    public static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return sp(c).getBoolean(K_ENABLED, false);
    }

    public static boolean setEnabled(Context c, boolean v) {
        return sp(c).edit().putBoolean(K_ENABLED, v).commit();
    }

    public static String str(Context c, String k, String def) {
        String v = sp(c).getString(k, def);
        return v == null ? def : v.trim();
    }

    /** 目标：QQ 号或备注名，多个用英文逗号分隔 */
    public static String target(Context c) {
        return str(c, K_TARGET, "");
    }

    public static int cooldown(Context c) {
        return sp(c).getInt(K_COOLDOWN, 8);
    }

    public static String persona(Context c) {
        return str(c, K_PERSONA,
                "你叫大肥鱼，一个懒散的网友。说话很短，口语化，最多一句。"
                        + "不解释自己，不自称机器人或AI，不卖萌不粘人。");
    }

    /** 单向历史条数上限 */
    public static int historyLimit(Context c) {
        return sp(c).getInt(K_LIMIT, 6);
    }

    public static String activeModel(Context c) {
        String m = str(c, K_MODEL, "");
        return m.isEmpty() ? "gpt-4o-mini" : m;
    }

    public static boolean configured(Context c) {
        return !str(c, K_BASE_URL, "").isEmpty() && !str(c, K_API_KEY, "").isEmpty();
    }
}
