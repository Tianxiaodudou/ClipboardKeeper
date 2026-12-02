package com.tianxiaodudou.clipboardkeeper.ui;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 「拒绝读取剪贴板」名单：存 Settings.Global，默认空 = 全部允许。Hook 侧按同一 key 读取。 */
public final class ReadPermissionStore {

    public static final String KEY = "clipboard_keeper_read_denylist";

    private ReadPermissionStore() {
    }

    public static Set<String> load() {
        return parse(RootShell.readSettingRaw(KEY));
    }

    public static Set<String> parse(String raw) {
        if (raw == null) return Collections.emptySet();
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "null".equals(trimmed)) return Collections.emptySet();
        Set<String> out = new HashSet<>();
        try {
            JSONArray array = new JSONArray(trimmed);
            for (int i = 0; i < array.length(); i++) {
                String pkg = array.optString(i, "");
                if (!pkg.isEmpty()) out.add(pkg);
            }
        } catch (Throwable ignored) {
            // 兼容逗号分隔的旧格式
            for (String pkg : trimmed.split(",")) {
                String value = pkg.trim();
                if (!value.isEmpty()) out.add(value);
            }
        }
        return out;
    }

    public static String toJson(Set<String> denied) {
        try {
            List<String> sorted = new ArrayList<>(denied);
            Collections.sort(sorted);
            JSONArray array = new JSONArray();
            for (String pkg : sorted) array.put(pkg);
            return array.toString();
        } catch (Throwable t) {
            return "[]";
        }
    }

    public static boolean save(Set<String> denied) {
        return RootShell.writeSettingString(KEY, toJson(denied));
    }
}
