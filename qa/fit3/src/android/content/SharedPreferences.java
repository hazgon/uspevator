package android.content;

import java.util.*;

public class SharedPreferences {
    public final Map<String, Object> all = new HashMap<>();

    public long getLong(String k, long d) {
        return all.containsKey(k) ? (Long) all.get(k) : d;
    }

    public String getString(String k, String d) {
        return all.containsKey(k) ? (String) all.get(k) : d;
    }

    public Editor edit() {
        return new Editor();
    }

    public class Editor {
        Map<String, Object> m = new HashMap<>();

        public Editor putString(String k, String v) {
            m.put(k, v);
            return this;
        }

        public Editor putLong(String k, long v) {
            m.put(k, v);
            return this;
        }

        public boolean commit() {
            all.putAll(m);
            return true;
        }
    }
}
