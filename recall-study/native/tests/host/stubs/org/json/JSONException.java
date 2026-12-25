package org.json;

/** Minimal host-JVM stub matching Android's org.json.JSONException. */
public class JSONException extends Exception {
    public JSONException(String message) {
        super(message);
    }

    public JSONException(String message, Throwable cause) {
        super(message, cause);
    }
}
