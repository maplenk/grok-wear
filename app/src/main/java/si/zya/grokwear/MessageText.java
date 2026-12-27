package si.zya.grokwear;

import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * Small, non-HTML display normalizer. Stored and model-facing messages are never changed.
 * Every pattern runs in linear time, since replies can be long and are shown on the main thread: line-start
 * whitespace is bounded ({0,32}, as \s also spans blank lines), and links go through unlink().
 */
final class MessageText {
    private static final Pattern FENCE = Pattern.compile("(?m)^\\s{0,32}```[^\\n]*\\n?");
    private static final Pattern BOLD_STAR = Pattern.compile("(?s)\\*\\*(.+?)\\*\\*");
    private static final Pattern BOLD_UNDER = Pattern.compile("(?s)__(.+?)__");
    private static final Pattern STRIKE = Pattern.compile("(?s)~~(.+?)~~");
    private static final Pattern CODE = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern HEADING = Pattern.compile("(?m)^\\s{0,3}#{1,6}\\s+");
    private static final Pattern HEADING_STYLED = Pattern.compile("(?m)^\\s{0,3}#{1,6}\\s+(.+)$");
    private static final Pattern QUOTE = Pattern.compile("(?m)^\\s{0,32}>\\s?");
    private static final Pattern BULLET = Pattern.compile("(?m)^\\s{0,32}[-*]\\s+");
    private static final Pattern ITALIC_STAR = Pattern.compile("(?<![\\w*])\\*([^*\\n]+)\\*(?!\\w)");
    private static final Pattern ITALIC_UNDER = Pattern.compile("(?<![\\w_])_([^_\\n]+)_(?!\\w)");
    private static final int[] EMPTY_BOLD = new int[0];

    private MessageText() {}

    private static boolean hasMarkupChar(String s) {
        for (int i = 0, n = s.length(); i < n; i++) {
            char c = s.charAt(i);
            if (c == '`' || c == '*' || c == '_' || c == '~' || c == '[' || c == '#' || c == '>' || c == '-') return true;
        }
        return false;
    }

    static String plain(String value) {
        if (value == null || value.isEmpty()) return "";
        if (!hasMarkupChar(value)) return value.trim();
        String text = value;
        if (text.indexOf("```") >= 0) text = FENCE.matcher(text).replaceAll("");
        if (text.indexOf("**") >= 0) text = BOLD_STAR.matcher(text).replaceAll("$1");
        if (text.indexOf("__") >= 0) text = BOLD_UNDER.matcher(text).replaceAll("$1");
        if (text.indexOf("~~") >= 0) text = STRIKE.matcher(text).replaceAll("$1");
        if (text.indexOf('`') >= 0) text = CODE.matcher(text).replaceAll("$1");
        if (text.indexOf('[') >= 0) text = unlink(text);
        if (text.indexOf('#') >= 0) text = HEADING.matcher(text).replaceAll("");
        if (text.indexOf('>') >= 0) text = QUOTE.matcher(text).replaceAll("");
        if (text.indexOf('-') >= 0 || text.indexOf('*') >= 0) text = BULLET.matcher(text).replaceAll("• ");
        if (text.indexOf('*') >= 0) text = ITALIC_STAR.matcher(text).replaceAll("$1");
        if (text.indexOf('_') >= 0) text = ITALIC_UNDER.matcher(text).replaceAll("$1");
        return text.trim();
    }
    /** Display text plus bold ranges (start, end pairs), so key words and numbers stay bold on the watch. */
    static final class Styled {
        final String text;final int[] bold;
        Styled(String text,int[] bold){this.text=text;this.bold=bold;}
    }
    /** Like {@link #plain}, but **bold**, __bold__ and headings become bold ranges instead of disappearing. */
    static Styled styled(String value) {
        if (value == null || value.isEmpty()) return new Styled("", EMPTY_BOLD);
        if (!hasMarkupChar(value)) return new Styled(value.trim(), EMPTY_BOLD);
        String text = value;
        if (text.indexOf("```") >= 0) text = FENCE.matcher(text).replaceAll("");
        if (text.indexOf('#') >= 0) text = HEADING_STYLED.matcher(text).replaceAll("**$1**");
        if (text.indexOf("__") >= 0) text = BOLD_UNDER.matcher(text).replaceAll("**$1**");
        if (text.indexOf("~~") >= 0) text = STRIKE.matcher(text).replaceAll("$1");
        if (text.indexOf('`') >= 0) text = CODE.matcher(text).replaceAll("$1");
        if (text.indexOf('[') >= 0) text = unlink(text);
        if (text.indexOf('>') >= 0) text = QUOTE.matcher(text).replaceAll("");
        if (text.indexOf('-') >= 0 || text.indexOf('*') >= 0) text = BULLET.matcher(text).replaceAll("• ");
        if (text.indexOf('*') >= 0) text = ITALIC_STAR.matcher(text).replaceAll("$1");
        if (text.indexOf('_') >= 0) text = ITALIC_UNDER.matcher(text).replaceAll("$1");
        if (text.indexOf("**") < 0) return new Styled(text.trim(), EMPTY_BOLD);
        StringBuilder out = new StringBuilder(text.length());
        int[] ranges = new int[16];int rc = 0;
        int at = 0;
        while (at < text.length()) {
            int open = text.indexOf("**", at), close = open < 0 ? -1 : text.indexOf("**", open + 2);
            // An unmatched or empty marker stays as written, like plain().
            if (open < 0 || close < 0 || close == open + 2) { out.append(text, at, text.length()); break; }
            out.append(text, at, open);int start = out.length();out.append(text, open + 2, close);
            if (rc + 2 > ranges.length) ranges = Arrays.copyOf(ranges, ranges.length * 2);
            ranges[rc++] = start;ranges[rc++] = out.length();at = close + 2;
        }
        String raw = out.toString();int lead = 0, end = raw.length();
        while (lead < end && Character.isWhitespace(raw.charAt(lead))) lead++;
        while (end > lead && Character.isWhitespace(raw.charAt(end - 1))) end--;
        String trimmed = raw.substring(lead, end);
        int[] kept = new int[rc];int kc = 0;
        for (int i = 0; i + 1 < rc; i += 2) {
            int a = Math.max(0, ranges[i] - lead), b = Math.min(trimmed.length(), ranges[i + 1] - lead);
            if (b > a) { kept[kc++] = a;kept[kc++] = b; }
        }
        return new Styled(trimmed, kc == kept.length ? kept : Arrays.copyOf(kept, kc));
    }
    /**
     * The regex !?\[([^\]\n]+)\]\([^\n)]*\) replaced by its link text, with the same matches, in one pass. A link's
     * text runs to the first "]" on its line, so every "[" before that "]" shares one scan (as a regex, a long run of
     * "[" was quadratic).
     */
    static String unlink(String s) {
        StringBuilder out = new StringBuilder(s.length());
        int n = s.length(), i = 0, close = -1, paren = -1;
        while (i < n) {
            char c = s.charAt(i);
            int open = c == '[' ? i : c == '!' && i + 1 < n && s.charAt(i + 1) == '[' ? i + 1 : -1;
            if (open >= 0) {
                if (close <= open) {
                    close = open + 1;while (close < n && s.charAt(close) != ']' && s.charAt(close) != '\n') close++;
                    paren = -1;
                    if (close + 1 < n && s.charAt(close) == ']' && s.charAt(close + 1) == '(') {
                        int p = close + 2;while (p < n && s.charAt(p) != ')' && s.charAt(p) != '\n') p++;
                        if (p < n && s.charAt(p) == ')') paren = p;
                    }
                }
                if (paren >= 0 && close > open + 1) { out.append(s, open + 1, close);i = paren + 1;close = -1;continue; }
            }
            out.append(c);i++;
        }
        return out.toString();
    }
    /** The text split where sentenceAt splits it; a sentence still arriving is the last one. */
    static java.util.List<String> sentences(String value) {
        java.util.ArrayList<String> parts = new java.util.ArrayList<>();
        if (value == null || value.isEmpty()) return parts;
        int start = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean boundary = (c == '.' || c == '!' || c == '?' || c == '\n') && (i + 1 == value.length() || Character.isWhitespace(value.charAt(i + 1)));
            if (!boundary) continue;
            String part = value.substring(start, i + 1).trim();
            if (!part.isEmpty()) parts.add(part);
            start = i + 1;
        }
        String rest = value.substring(start).trim();
        if (!rest.isEmpty()) parts.add(rest);
        return parts;
    }
    /** The sentence containing the given fraction of the text (0..1), for captions that follow speech. */
    static String sentenceAt(String value, double fraction) {
        if (value == null || value.isEmpty()) return "";
        int at = (int) Math.round(Math.max(0, Math.min(1, fraction)) * value.length());
        int start = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean boundary = (c == '.' || c == '!' || c == '?' || c == '\n') && (i + 1 == value.length() || Character.isWhitespace(value.charAt(i + 1)));
            if (!boundary) continue;
            int end = i + 1;
            if (at < end || end == value.length()) return value.substring(start, end).trim();
            start = end;
        }
        return value.substring(start).trim();
    }
}
