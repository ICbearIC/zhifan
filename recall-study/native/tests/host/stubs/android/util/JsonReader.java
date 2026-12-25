package android.util;

import java.io.Closeable;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayDeque;
import java.util.Deque;

/** Strict RFC 8259 streaming JsonReader stub for host-JVM tests (no trailing commas, no unquoted names). */
public final class JsonReader implements Closeable {
    private static final int EMPTY_DOCUMENT = 0;
    private static final int NONEMPTY_DOCUMENT = 1;
    private static final int EMPTY_ARRAY = 2;
    private static final int NONEMPTY_ARRAY = 3;
    private static final int EMPTY_OBJECT = 4;
    private static final int DANGLING_NAME = 5;
    private static final int NONEMPTY_OBJECT = 6;
    private static final int CLOSED = 7;

    private final Reader in;
    private final Deque<Integer> stack = new ArrayDeque<>();
    private int pushback = -2; // -2 means none, -1 means EOF
    private JsonToken peeked;
    private String peekedString;
    private Boolean peekedBool;

    public JsonReader(Reader in) {
        if (in == null) throw new NullPointerException("in == null");
        this.in = in;
        stack.push(EMPTY_DOCUMENT);
    }

    private int readChar() throws IOException {
        if (pushback != -2) {
            int c = pushback;
            pushback = -2;
            return c;
        }
        return in.read();
    }

    private void unread(int c) {
        pushback = c;
    }

    private int nextNonWhitespace(boolean throwOnEof) throws IOException {
        while (true) {
            int c = readChar();
            if (c == -1) {
                if (throwOnEof) throw new IOException("End of input");
                return -1;
            }
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') continue;
            return c;
        }
    }

    private JsonToken doPeek() throws IOException {
        if (peeked != null) return peeked;
        int scope = stack.isEmpty() ? CLOSED : stack.peek();
        if (scope == CLOSED) throw new IllegalStateException("JsonReader is closed");

        if (scope == EMPTY_ARRAY) {
            stack.pop();
            stack.push(NONEMPTY_ARRAY);
            int c = nextNonWhitespace(true);
            if (c == ']') return peeked = JsonToken.END_ARRAY;
            unread(c);
            return peeked = peekValue();
        } else if (scope == NONEMPTY_ARRAY) {
            int c = nextNonWhitespace(true);
            if (c == ']') return peeked = JsonToken.END_ARRAY;
            if (c == ',') return peeked = peekValue();
            throw new IOException("Expected ',' or ']'");
        } else if (scope == EMPTY_OBJECT || scope == NONEMPTY_OBJECT) {
            if (scope == NONEMPTY_OBJECT) {
                int sep = nextNonWhitespace(true);
                if (sep == '}') return peeked = JsonToken.END_OBJECT;
                if (sep != ',') throw new IOException("Expected ',' or '}'");
            }
            int c = nextNonWhitespace(true);
            if (c == '}') {
                if (scope == NONEMPTY_OBJECT) throw new IOException("Trailing comma in object");
                return peeked = JsonToken.END_OBJECT;
            }
            if (c != '"') throw new IOException("Expected '\"' for object name");
            peekedString = readQuotedString();
            stack.pop();
            stack.push(DANGLING_NAME);
            return peeked = JsonToken.NAME;
        } else if (scope == DANGLING_NAME) {
            int c = nextNonWhitespace(true);
            if (c != ':') throw new IOException("Expected ':' after object name");
            stack.pop();
            stack.push(NONEMPTY_OBJECT);
            return peeked = peekValue();
        } else if (scope == EMPTY_DOCUMENT) {
            int c = nextNonWhitespace(false);
            if (c == -1) return peeked = JsonToken.END_DOCUMENT;
            unread(c);
            stack.pop();
            stack.push(NONEMPTY_DOCUMENT);
            return peeked = peekValue();
        } else if (scope == NONEMPTY_DOCUMENT) {
            int c = nextNonWhitespace(false);
            if (c == -1) return peeked = JsonToken.END_DOCUMENT;
            throw new IOException("Unexpected trailing character after JSON document");
        }
        throw new IllegalStateException("Unexpected reader state: " + scope);
    }

    private JsonToken peekValue() throws IOException {
        int c = nextNonWhitespace(true);
        switch (c) {
            case '{': return JsonToken.BEGIN_OBJECT;
            case '[': return JsonToken.BEGIN_ARRAY;
            case '"':
                peekedString = readQuotedString();
                return JsonToken.STRING;
            case 't':
                expectLiteral("rue");
                peekedBool = Boolean.TRUE;
                return JsonToken.BOOLEAN;
            case 'f':
                expectLiteral("alse");
                peekedBool = Boolean.FALSE;
                return JsonToken.BOOLEAN;
            case 'n':
                expectLiteral("ull");
                return JsonToken.NULL;
            default:
                if (c == '-' || (c >= '0' && c <= '9')) {
                    peekedString = readNumber(c);
                    return JsonToken.NUMBER;
                }
                throw new IOException("Unexpected character: " + (char) c);
        }
    }

    private void expectLiteral(String rest) throws IOException {
        for (int i = 0; i < rest.length(); i++) {
            int c = readChar();
            if (c != rest.charAt(i)) throw new IOException("Invalid literal");
        }
        int next = readChar();
        if (next != -1) {
            if (!isValueDelimiter(next)) throw new IOException("Invalid literal terminator");
            unread(next);
        }
    }

    private static boolean isValueDelimiter(int c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\n'
                || c == ',' || c == '}' || c == ']' || c == ':';
    }

    private String readNumber(int first) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c = first;
        if (c == '-') {
            sb.append((char) c);
            c = readChar();
            if (c < '0' || c > '9') throw new IOException("Invalid number after '-'");
        }
        if (c == '0') {
            sb.append('0');
            c = readChar();
            if (c >= '0' && c <= '9') throw new IOException("Leading zero in number");
        } else if (c >= '1' && c <= '9') {
            while (c >= '0' && c <= '9') {
                sb.append((char) c);
                c = readChar();
            }
        } else {
            throw new IOException("Invalid number");
        }
        if (c == '.') {
            sb.append('.');
            c = readChar();
            if (c < '0' || c > '9') throw new IOException("Expected digit after '.'");
            while (c >= '0' && c <= '9') {
                sb.append((char) c);
                c = readChar();
            }
        }
        if (c == 'e' || c == 'E') {
            sb.append((char) c);
            c = readChar();
            if (c == '+' || c == '-') {
                sb.append((char) c);
                c = readChar();
            }
            if (c < '0' || c > '9') throw new IOException("Expected digit in exponent");
            while (c >= '0' && c <= '9') {
                sb.append((char) c);
                c = readChar();
            }
        }
        if (c != -1) {
            if (!isValueDelimiter(c)) throw new IOException("Invalid number terminator: " + (char) c);
            unread(c);
        }
        return sb.toString();
    }

    private String readQuotedString() throws IOException {
        StringBuilder sb = new StringBuilder();
        while (true) {
            int c = readChar();
            if (c == -1) throw new IOException("Unterminated string");
            if (c == '"') return sb.toString();
            if (c < 0x20) throw new IOException("Unescaped control character in string");
            if (c == '\\') {
                int esc = readChar();
                if (esc == -1) throw new IOException("Unterminated escape");
                switch (esc) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        int code = 0;
                        for (int i = 0; i < 4; i++) {
                            int h = readChar();
                            int digit = Character.digit(h, 16);
                            if (digit < 0) throw new IOException("Invalid unicode escape");
                            code = (code << 4) | digit;
                        }
                        sb.append((char) code);
                        break;
                    default:
                        throw new IOException("Invalid escape sequence: \\" + (char) esc);
                }
            } else {
                sb.append((char) c);
            }
        }
    }

    public JsonToken peek() throws IOException {
        return doPeek();
    }

    public boolean hasNext() throws IOException {
        JsonToken t = doPeek();
        return t != JsonToken.END_OBJECT && t != JsonToken.END_ARRAY && t != JsonToken.END_DOCUMENT;
    }

    public void beginArray() throws IOException {
        if (doPeek() != JsonToken.BEGIN_ARRAY) throw new IllegalStateException("Expected BEGIN_ARRAY but was " + peeked);
        peeked = null;
        stack.push(EMPTY_ARRAY);
    }

    public void endArray() throws IOException {
        if (doPeek() != JsonToken.END_ARRAY) throw new IllegalStateException("Expected END_ARRAY but was " + peeked);
        peeked = null;
        stack.pop();
    }

    public void beginObject() throws IOException {
        if (doPeek() != JsonToken.BEGIN_OBJECT) throw new IllegalStateException("Expected BEGIN_OBJECT but was " + peeked);
        peeked = null;
        stack.push(EMPTY_OBJECT);
    }

    public void endObject() throws IOException {
        if (doPeek() != JsonToken.END_OBJECT) throw new IllegalStateException("Expected END_OBJECT but was " + peeked);
        peeked = null;
        stack.pop();
    }

    public String nextName() throws IOException {
        if (doPeek() != JsonToken.NAME) throw new IllegalStateException("Expected NAME but was " + peeked);
        peeked = null;
        String s = peekedString;
        peekedString = null;
        return s;
    }

    public String nextString() throws IOException {
        JsonToken t = doPeek();
        if (t != JsonToken.STRING && t != JsonToken.NUMBER) {
            throw new IllegalStateException("Expected STRING but was " + t);
        }
        peeked = null;
        String s = peekedString;
        peekedString = null;
        return s;
    }

    public boolean nextBoolean() throws IOException {
        if (doPeek() != JsonToken.BOOLEAN) throw new IllegalStateException("Expected BOOLEAN but was " + peeked);
        peeked = null;
        boolean b = peekedBool;
        peekedBool = null;
        return b;
    }

    public void nextNull() throws IOException {
        if (doPeek() != JsonToken.NULL) throw new IllegalStateException("Expected NULL but was " + peeked);
        peeked = null;
    }

    public double nextDouble() throws IOException {
        return Double.parseDouble(nextString());
    }

    public long nextLong() throws IOException {
        String s = nextString();
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            double d = Double.parseDouble(s);
            long l = (long) d;
            if (l != d) throw new NumberFormatException("Expected long but was " + s);
            return l;
        }
    }

    public int nextInt() throws IOException {
        long l = nextLong();
        int i = (int) l;
        if (i != l) throw new NumberFormatException("Expected int but was " + l);
        return i;
    }

    @Override
    public void close() throws IOException {
        stack.clear();
        stack.push(CLOSED);
        peeked = null;
        peekedString = null;
        in.close();
    }
}
