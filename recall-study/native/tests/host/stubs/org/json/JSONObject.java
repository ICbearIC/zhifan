package org.json;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.StringReader;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Minimal strict host-JVM stub matching Android's org.json.JSONObject semantics. */
public class JSONObject {
    public static final Object NULL = new Object() {
        @Override public boolean equals(Object o) { return o == null || o == this; }
        @Override public int hashCode() { return 0; }
        @Override public String toString() { return "null"; }
    };

    private final Map<String, Object> map = new LinkedHashMap<>();

    public JSONObject() {}

    public JSONObject(String json) throws JSONException {
        if (json == null) throw new JSONException("Null JSON input");
        try (JsonReader r = new JsonReader(new StringReader(json))) {
            Object parsed = readValue(r);
            if (!(parsed instanceof JSONObject)) {
                throw new JSONException("Value cannot be converted to JSONObject");
            }
            if (r.peek() != JsonToken.END_DOCUMENT) {
                throw new JSONException("Trailing characters after JSON object");
            }
            this.map.putAll(((JSONObject) parsed).map);
        } catch (JSONException e) {
            throw e;
        } catch (Exception e) {
            throw new JSONException(e.getMessage(), e);
        }
    }

    static Object readValue(JsonReader r) throws Exception {
        JsonToken t = r.peek();
        switch (t) {
            case BEGIN_OBJECT: {
                JSONObject o = new JSONObject();
                r.beginObject();
                while (r.hasNext()) {
                    String key = r.nextName();
                    o.map.put(key, readValue(r));
                }
                r.endObject();
                return o;
            }
            case BEGIN_ARRAY: {
                JSONArray a = new JSONArray();
                r.beginArray();
                while (r.hasNext()) a.put(readValue(r));
                r.endArray();
                return a;
            }
            case STRING: return r.nextString();
            case BOOLEAN: return r.nextBoolean();
            case NUMBER: {
                String n = r.nextString();
                if (n.indexOf('.') >= 0 || n.indexOf('e') >= 0 || n.indexOf('E') >= 0) {
                    return Double.parseDouble(n);
                }
                try { return Long.parseLong(n); }
                catch (NumberFormatException e) { return Double.parseDouble(n); }
            }
            case NULL:
                r.nextNull();
                return NULL;
            default:
                throw new JSONException("Unexpected token: " + t);
        }
    }

    static Object checkNumber(Object value) throws JSONException {
        if (value instanceof Double) {
            double d = (Double) value;
            if (!Double.isFinite(d)) throw new JSONException("Forbidden numeric value: " + d);
        } else if (value instanceof Float) {
            float f = (Float) value;
            if (!Float.isFinite(f)) throw new JSONException("Forbidden numeric value: " + f);
        }
        return value;
    }

    public int length() { return map.size(); }
    public boolean has(String name) { return map.containsKey(name); }
    public boolean isNull(String name) {
        Object v = map.get(name);
        return v == null || v == NULL;
    }

    public Iterator<String> keys() { return map.keySet().iterator(); }

    public Object opt(String name) { return name == null ? null : map.get(name); }
    public Object get(String name) throws JSONException {
        if (name == null || !map.containsKey(name)) throw new JSONException("No value for " + name);
        return map.get(name);
    }

    public Object remove(String name) { return name == null ? null : map.remove(name); }

    public JSONObject put(String name, boolean value) throws JSONException { return put(name, Boolean.valueOf(value)); }
    public JSONObject put(String name, int value) throws JSONException { return put(name, Integer.valueOf(value)); }
    public JSONObject put(String name, long value) throws JSONException { return put(name, Long.valueOf(value)); }
    public JSONObject put(String name, double value) throws JSONException { return put(name, Double.valueOf(value)); }

    public JSONObject put(String name, Object value) throws JSONException {
        if (name == null) throw new JSONException("Null key");
        if (value == null) {
            map.remove(name);
            return this;
        }
        checkNumber(value);
        map.put(name, value);
        return this;
    }

    public boolean optBoolean(String name) { return optBoolean(name, false); }
    public boolean optBoolean(String name, boolean fallback) {
        Object v = opt(name);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            if ("true".equalsIgnoreCase((String) v)) return true;
            if ("false".equalsIgnoreCase((String) v)) return false;
        }
        return fallback;
    }

    public boolean getBoolean(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            if ("true".equalsIgnoreCase((String) v)) return true;
            if ("false".equalsIgnoreCase((String) v)) return false;
        }
        throw new JSONException("Value for " + name + " cannot be converted to boolean");
    }

    static Double toDouble(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try { return Double.parseDouble((String) v); }
            catch (NumberFormatException ignored) { return null; }
        }
        return null;
    }

    public int optInt(String name) { return optInt(name, 0); }
    public int optInt(String name, int fallback) {
        Double d = toDouble(opt(name));
        return d == null ? fallback : d.intValue();
    }
    public int getInt(String name) throws JSONException {
        Double d = toDouble(get(name));
        if (d == null) throw new JSONException("Value for " + name + " cannot be converted to int");
        return d.intValue();
    }

    public long optLong(String name) { return optLong(name, 0L); }
    public long optLong(String name, long fallback) {
        Double d = toDouble(opt(name));
        return d == null ? fallback : d.longValue();
    }
    public long getLong(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof Long) return (Long) v;
        if (v instanceof Integer || v instanceof Short || v instanceof Byte) return ((Number) v).longValue();
        Double d = toDouble(v);
        if (d == null) throw new JSONException("Value for " + name + " cannot be converted to long");
        return d.longValue();
    }

    public double optDouble(String name) { return optDouble(name, Double.NaN); }
    public double optDouble(String name, double fallback) {
        Double d = toDouble(opt(name));
        return d == null ? fallback : d;
    }
    public double getDouble(String name) throws JSONException {
        Double d = toDouble(get(name));
        if (d == null) throw new JSONException("Value for " + name + " cannot be converted to double");
        return d;
    }

    public String optString(String name) { return optString(name, ""); }
    public String optString(String name, String fallback) {
        Object v = opt(name);
        if (v == null || v == NULL) return fallback;
        return toJsonText(v);
    }
    public String getString(String name) throws JSONException {
        Object v = get(name);
        if (v == NULL) throw new JSONException("Value for " + name + " is null");
        return toJsonText(v);
    }

    static String toJsonText(Object v) {
        if (v instanceof String) return (String) v;
        if (v instanceof Number || v instanceof Boolean) return String.valueOf(v);
        return v.toString();
    }

    public JSONObject optJSONObject(String name) {
        Object v = opt(name);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }
    public JSONObject getJSONObject(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof JSONObject) return (JSONObject) v;
        throw new JSONException("Value for " + name + " is not a JSONObject");
    }

    public JSONArray optJSONArray(String name) {
        Object v = opt(name);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }
    public JSONArray getJSONArray(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof JSONArray) return (JSONArray) v;
        throw new JSONException("Value for " + name + " is not a JSONArray");
    }

    public static String quote(String data) {
        if (data == null || data.isEmpty()) return "\"\"";
        StringBuilder sb = new StringBuilder(data.length() + 4);
        appendString(sb, data);
        return sb.toString();
    }

    static void appendString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }

    static void appendValue(StringBuilder sb, Object v) {
        if (v == null || v == NULL) {
            sb.append("null");
        } else if (v instanceof JSONObject || v instanceof JSONArray || v instanceof Boolean || v instanceof Number) {
            sb.append(v.toString());
        } else {
            appendString(sb, String.valueOf(v));
        }
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            appendString(sb, e.getKey());
            sb.append(':');
            appendValue(sb, e.getValue());
        }
        sb.append('}');
        return sb.toString();
    }
}
