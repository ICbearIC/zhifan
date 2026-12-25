package org.json;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Minimal strict host-JVM stub matching Android's org.json.JSONArray semantics. */
public class JSONArray {
    private final List<Object> values = new ArrayList<>();

    public JSONArray() {}

    public JSONArray(Collection<?> copyFrom) {
        if (copyFrom != null) {
            for (Object o : copyFrom) {
                values.add(o == null ? JSONObject.NULL : o);
            }
        }
    }

    public JSONArray(String json) throws JSONException {
        if (json == null) throw new JSONException("Null JSON input");
        try (JsonReader r = new JsonReader(new StringReader(json))) {
            Object parsed = JSONObject.readValue(r);
            if (!(parsed instanceof JSONArray)) {
                throw new JSONException("Value cannot be converted to JSONArray");
            }
            if (r.peek() != JsonToken.END_DOCUMENT) {
                throw new JSONException("Trailing characters after JSON array");
            }
            this.values.addAll(((JSONArray) parsed).values);
        } catch (JSONException e) {
            throw e;
        } catch (Exception e) {
            throw new JSONException(e.getMessage(), e);
        }
    }

    public int length() { return values.size(); }

    public Object opt(int index) {
        return index < 0 || index >= values.size() ? null : values.get(index);
    }

    public Object get(int index) throws JSONException {
        if (index < 0 || index >= values.size()) throw new JSONException("Index " + index + " out of range");
        return values.get(index);
    }

    public Object remove(int index) {
        return index < 0 || index >= values.size() ? null : values.remove(index);
    }

    public JSONArray put(boolean value) { values.add(Boolean.valueOf(value)); return this; }
    public JSONArray put(int value) { values.add(Integer.valueOf(value)); return this; }
    public JSONArray put(long value) { values.add(Long.valueOf(value)); return this; }
    public JSONArray put(double value) throws JSONException {
        JSONObject.checkNumber(value);
        values.add(Double.valueOf(value));
        return this;
    }
    public JSONArray put(Object value) {
        values.add(value == null ? JSONObject.NULL : value);
        return this;
    }

    public JSONArray put(int index, Object value) throws JSONException {
        if (index < 0) throw new JSONException("Negative index: " + index);
        JSONObject.checkNumber(value);
        while (values.size() <= index) values.add(JSONObject.NULL);
        values.set(index, value == null ? JSONObject.NULL : value);
        return this;
    }

    public String optString(int index) { return optString(index, ""); }
    public String optString(int index, String fallback) {
        Object v = opt(index);
        if (v == null || v == JSONObject.NULL) return fallback;
        return JSONObject.toJsonText(v);
    }
    public String getString(int index) throws JSONException {
        Object v = get(index);
        if (v == JSONObject.NULL) throw new JSONException("Value at " + index + " is null");
        return JSONObject.toJsonText(v);
    }

    public int optInt(int index) { return optInt(index, 0); }
    public int optInt(int index, int fallback) {
        Double d = JSONObject.toDouble(opt(index));
        return d == null ? fallback : d.intValue();
    }
    public int getInt(int index) throws JSONException {
        Double d = JSONObject.toDouble(get(index));
        if (d == null) throw new JSONException("Value at " + index + " cannot be converted to int");
        return d.intValue();
    }

    public long optLong(int index) { return optLong(index, 0L); }
    public long optLong(int index, long fallback) {
        Double d = JSONObject.toDouble(opt(index));
        return d == null ? fallback : d.longValue();
    }
    public long getLong(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof Long) return (Long) v;
        if (v instanceof Integer || v instanceof Short || v instanceof Byte) return ((Number) v).longValue();
        Double d = JSONObject.toDouble(v);
        if (d == null) throw new JSONException("Value at " + index + " cannot be converted to long");
        return d.longValue();
    }

    public double optDouble(int index) { return optDouble(index, Double.NaN); }
    public double optDouble(int index, double fallback) {
        Double d = JSONObject.toDouble(opt(index));
        return d == null ? fallback : d;
    }
    public double getDouble(int index) throws JSONException {
        Double d = JSONObject.toDouble(get(index));
        if (d == null) throw new JSONException("Value at " + index + " cannot be converted to double");
        return d;
    }

    public boolean optBoolean(int index) { return optBoolean(index, false); }
    public boolean optBoolean(int index, boolean fallback) {
        Object v = opt(index);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            if ("true".equalsIgnoreCase((String) v)) return true;
            if ("false".equalsIgnoreCase((String) v)) return false;
        }
        return fallback;
    }

    public JSONObject optJSONObject(int index) {
        Object v = opt(index);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }
    public JSONObject getJSONObject(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof JSONObject) return (JSONObject) v;
        throw new JSONException("Value at " + index + " is not a JSONObject");
    }

    public JSONArray optJSONArray(int index) {
        Object v = opt(index);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }
    public JSONArray getJSONArray(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof JSONArray) return (JSONArray) v;
        throw new JSONException("Value at " + index + " is not a JSONArray");
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(',');
            JSONObject.appendValue(sb, values.get(i));
        }
        sb.append(']');
        return sb.toString();
    }
}
