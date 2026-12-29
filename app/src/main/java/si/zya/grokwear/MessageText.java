package si.zya.grokwear;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Small, non-HTML display normalizer. Stored and model-facing messages are never changed.
 * Every pattern runs in linear time, since replies can be long and are shown on the main thread: line-start
 * whitespace is bounded ({0,32}, as \s also spans blank lines), and links and tables are parsed in single passes.
 */
final class MessageText {
    private MessageText() {}
    private static final int MAX_LINKS = 20, MAX_URL = 2048;
    private static final Pattern CODE_FENCE = Pattern.compile("(?m)^\\s{0,32}```[^\\n]*\\n?");
    private static final Pattern BOLD_STAR = Pattern.compile("(?s)\\*\\*(.+?)\\*\\*");
    private static final Pattern BOLD_UNDER = Pattern.compile("(?s)__(.+?)__");
    private static final Pattern STRIKE = Pattern.compile("(?s)~~(.+?)~~");
    private static final Pattern INLINE_CODE = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern HEADING_PLAIN = Pattern.compile("(?m)^\\s{0,3}#{1,6}\\s+");
    private static final Pattern HEADING_STYLED = Pattern.compile("(?m)^\\s{0,3}#{1,6}\\s+(.+)$");
    private static final Pattern BLOCKQUOTE = Pattern.compile("(?m)^\\s{0,32}>\\s?");
    private static final Pattern BULLET = Pattern.compile("(?m)^\\s{0,32}[-*]\\s+");
    private static final Pattern ITALIC_STAR = Pattern.compile("(?<![\\w*])\\*([^*\\n]+)\\*(?!\\w)");
    private static final Pattern ITALIC_UNDER = Pattern.compile("(?<![\\w_])_([^_\\n]+)_(?!\\w)");

    /** A validated http(s) link kept alongside a message for a later "Open on phone". */
    static final class Link {
        final String label, url, host;
        Link(String label, String url, String host) { this.label = label; this.url = url; this.host = host; }
    }

    /** Most messages are plain words: one scan instead of a dozen patterns. */
    private static boolean hasMarkup(String s) {
        for (int i = 0, n = s.length(); i < n; i++) {
            char c = s.charAt(i);
            if (c == '`' || c == '*' || c == '_' || c == '~' || c == '[' || c == '#' || c == '>' || c == '-' || c == '|') return true;
            if (c == '/' && i > 1 && s.charAt(i - 1) == '/' && s.charAt(i - 2) == ':') return true;
        }
        return false;
    }

    /**
     * At most max characters, never ending in half an emoji: half of one has no UTF-8 form, so it can't be saved or
     * sent as it is.
     */
    static String cut(String text, int max) {
        if (text.length() <= max) return text;
        return text.substring(0, max > 0 && Character.isHighSurrogate(text.charAt(max - 1)) ? max - 1 : max);
    }
    static String plain(String value) {
        if (value == null || value.isEmpty()) return "";
        if (!hasMarkup(value)) return value.trim();
        String text = tables(value);
        if (text.indexOf("```") >= 0) text = CODE_FENCE.matcher(text).replaceAll("");
        if (text.indexOf("**") >= 0) text = BOLD_STAR.matcher(text).replaceAll("$1");
        if (text.indexOf("__") >= 0) text = BOLD_UNDER.matcher(text).replaceAll("$1");
        if (text.indexOf("~~") >= 0) text = STRIKE.matcher(text).replaceAll("$1");
        if (text.indexOf('`') >= 0) text = INLINE_CODE.matcher(text).replaceAll("$1");
        text = unlink(text, null);
        text = sanitizeBareUrls(text, null);
        if (text.indexOf('#') >= 0) text = HEADING_PLAIN.matcher(text).replaceAll("");
        if (text.indexOf('>') >= 0) text = BLOCKQUOTE.matcher(text).replaceAll("");
        if (text.indexOf('-') >= 0 || text.indexOf('*') >= 0) text = BULLET.matcher(text).replaceAll("• ");
        if (text.indexOf('*') >= 0) text = ITALIC_STAR.matcher(text).replaceAll("$1");
        if (text.indexOf('_') >= 0) text = ITALIC_UNDER.matcher(text).replaceAll("$1");
        return text.trim();
    }

    /** Display text plus bold ranges (start, end pairs) and safe links kept for "open on phone". */
    static final class Styled {
        final String text; final int[] bold; final List<Link> links;
        Styled(String text, int[] bold) { this(text, bold, Collections.emptyList()); }
        Styled(String text, int[] bold, List<Link> links) { this.text = text; this.bold = bold; this.links = links; }
    }

    /** Like {@link #plain}, but **bold**, __bold__ and headings become bold ranges and safe links are collected. */
    static Styled styled(String value) {
        if (value == null || value.isEmpty()) return new Styled("", new int[0], Collections.emptyList());
        if (!hasMarkup(value)) return new Styled(value.trim(), new int[0], Collections.emptyList());
        String text = tables(value);
        if (text.indexOf("```") >= 0) text = CODE_FENCE.matcher(text).replaceAll("");
        if (text.indexOf('#') >= 0) text = HEADING_STYLED.matcher(text).replaceAll("**$1**");
        if (text.indexOf("__") >= 0) text = BOLD_UNDER.matcher(text).replaceAll("**$1**");
        if (text.indexOf("~~") >= 0) text = STRIKE.matcher(text).replaceAll("$1");
        if (text.indexOf('`') >= 0) text = INLINE_CODE.matcher(text).replaceAll("$1");
        ArrayList<Link> found = new ArrayList<>();
        text = unlink(text, found);
        text = sanitizeBareUrls(text, found);
        if (text.indexOf('>') >= 0) text = BLOCKQUOTE.matcher(text).replaceAll("");
        if (text.indexOf('-') >= 0 || text.indexOf('*') >= 0) text = BULLET.matcher(text).replaceAll("• ");
        if (text.indexOf('*') >= 0) text = ITALIC_STAR.matcher(text).replaceAll("$1");
        if (text.indexOf('_') >= 0) text = ITALIC_UNDER.matcher(text).replaceAll("$1");
        StringBuilder out = new StringBuilder(); ArrayList<Integer> ranges = new ArrayList<>();
        int at = 0;
        while (at < text.length()) {
            int open = text.indexOf("**", at), close = open < 0 ? -1 : text.indexOf("**", open + 2);
            // An unmatched or empty marker stays as written, like plain().
            if (open < 0 || close < 0 || close == open + 2) { out.append(text, at, text.length()); break; }
            out.append(text, at, open); int start = out.length(); out.append(text, open + 2, close);
            ranges.add(start); ranges.add(out.length()); at = close + 2;
        }
        String raw = out.toString(); int lead = 0, end = raw.length();
        while (lead < end && Character.isWhitespace(raw.charAt(lead))) lead++;
        while (end > lead && Character.isWhitespace(raw.charAt(end - 1))) end--;
        String trimmed = raw.substring(lead, end); ArrayList<Integer> kept = new ArrayList<>();
        for (int i = 0; i + 1 < ranges.size(); i += 2) {
            int a = Math.max(0, ranges.get(i) - lead), b = Math.min(trimmed.length(), ranges.get(i + 1) - lead);
            if (b > a) { kept.add(a); kept.add(b); }
        }
        int[] bold = new int[kept.size()]; for (int i = 0; i < bold.length; i++) bold[i] = kept.get(i);
        return new Styled(trimmed, bold, dedupeLinks(found));
    }

    /** In order: code, an escaped sign and an address stay as written; a link; a heading; bold. The first that fits at a place wins. */
    private static final Pattern FAITHFUL = Pattern.compile("```[\\s\\S]*?(?:```|\\z)|~~~[\\s\\S]*?(?:~~~|\\z)|`[^`\n]+`|\\\\.|(?<!!)\\[([^\\[\\]\n]+)\\]\\(([^()\\s]+)\\)|https?://\\S+|^#{1,6}[ \\t]+(\\S[^\n]*)$"
            + "|\\*\\*(?=\\S)((?:[^*`\n\\[\\]]++|`[^`*\n]+`|\\[[^\\[\\]*\n]+\\]\\([^()*\\s]+\\))+)(?<=\\S)\\*\\*(?![\\w*/])", Pattern.MULTILINE);
    /**
     * Terms you agree to, with nothing lost: headings and **bold** are drawn, a link keeps its whole address, and
     * everything else (tables, struck-out words, code) stays exactly as written.
     */
    static Styled faithful(String value) {
        StringBuilder out = new StringBuilder(); ArrayList<Integer> ranges = new ArrayList<>();
        faithful(value == null ? "" : value.trim(), out, ranges, false);
        int[] bold = new int[ranges.size()]; for (int i = 0; i < bold.length; i++) bold[i] = ranges.get(i);
        return new Styled(out.toString(), bold);
    }
    /** within: part of a heading, bold or link, where a new line's heading can't begin and bold isn't marked twice. */
    private static void faithful(String text, StringBuilder out, ArrayList<Integer> ranges, boolean within) {
        java.util.regex.Matcher found = FAITHFUL.matcher(text); int at = 0;
        while (found.find()) {
            out.append(text, at, found.start()); at = found.end();
            String heading = found.group(3), strong = found.group(4);
            if (found.group(1) != null) { faithful(found.group(1), out, ranges, true); out.append(" (").append(found.group(2)).append(')'); }
            else if (!within && (heading != null || strong != null)) { int start = out.length(); faithful(heading != null ? heading : strong, out, ranges, true); ranges.add(start); ranges.add(out.length()); }
            else out.append(found.group());
        }
        out.append(text, at, text.length());
    }

    /** Safe http(s) links in order (markdown links first, then bare URLs), deduplicated by full URL. */
    static List<Link> links(String value) {
        if (value == null || value.isEmpty()) return Collections.emptyList();
        ArrayList<Link> found = new ArrayList<>();
        String stripped = unlink(value, found);
        sanitizeBareUrls(stripped, found);
        return dedupeLinks(found);
    }

    private static List<Link> dedupeLinks(List<Link> raw) {
        if (raw.isEmpty()) return Collections.emptyList();
        ArrayList<Link> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Link link : raw) {
            if (out.size() >= MAX_LINKS) break;
            if (seen.add(link.url)) out.add(link);
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Validates an http(s) URL and returns its display site name (e.g. "example.com"), or null if the URL is
     * malformed, non-http(s), or hides its real site (userinfo @, backslash, percent-encoded/non-ASCII/punycode host,
     * raw IP address, single-label host, or non-standard port).
     */
    static String safeSite(String rawUrl) {
        if (rawUrl == null) return null;
        String url = rawUrl.trim();
        if (url.isEmpty() || url.length() > MAX_URL) return null;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c <= 0x20 || c == 0x7f || c == '\\') return null;
        }
        boolean https;
        int authorityStart;
        if (url.regionMatches(true, 0, "https://", 0, 8)) { https = true; authorityStart = 8; }
        else if (url.regionMatches(true, 0, "http://", 0, 7)) { https = false; authorityStart = 7; }
        else return null;
        int authorityEnd = url.length();
        for (int i = authorityStart; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') { authorityEnd = i; break; }
        }
        String authority = url.substring(authorityStart, authorityEnd);
        if (authority.isEmpty() || authority.length() > 260) return null;
        // Reject userinfo (@), percent-encoding (%), IPv6 brackets, or any non-ASCII/unexpected authority chars.
        int colon = -1;
        for (int i = 0; i < authority.length(); i++) {
            char c = authority.charAt(i);
            if (c == ':') {
                if (colon >= 0) return null;
                colon = i;
            } else if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '-')) {
                return null;
            }
        }
        String host = colon >= 0 ? authority.substring(0, colon) : authority;
        if (colon >= 0) {
            String port = authority.substring(colon + 1);
            if (!((https && "443".equals(port)) || (!https && "80".equals(port)))) return null;
        }
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.isEmpty() || lower.length() > 253 || lower.indexOf('.') < 0 || lower.startsWith(".") || lower.endsWith(".")) return null;
        String[] labels = lower.split("\\.", -1);
        if (labels.length < 2) return null;
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63 || label.startsWith("-") || label.endsWith("-")) return null;
            // Reject punycode (IDN homographs that hide another script behind ASCII).
            if (label.startsWith("xn--")) return null;
        }
        // Final label (TLD) must be alphabetic (rejects IPv4, integer/hex IPs, and numeric TLDs).
        String tld = labels[labels.length - 1];
        if (tld.length() < 2) return null;
        for (int i = 0; i < tld.length(); i++) {
            char c = tld.charAt(i);
            if (c < 'a' || c > 'z') return null;
        }
        try {
            URI parsed = new URI(url);
            String parsedHost = parsed.getHost();
            if (parsedHost == null || !lower.equals(parsedHost.toLowerCase(Locale.ROOT)) || parsed.getRawUserInfo() != null) return null;
        } catch (Exception malformed) { return null; }
        if (lower.startsWith("www.") && lower.indexOf('.', 4) >= 0) return lower.substring(4);
        return lower;
    }

    /**
     * Single-pass markdown link replacement: safe links [label](url) become "label (example.com)" (unless label
     * already names that site) and are recorded in {@code collected}; unsafe/non-http links and images ![alt](url)
     * keep only their label with no address shown or kept. Linear time even on long runs of "[".
     */
    static String unlink(String s) { return unlink(s, null); }

    private static String unlink(String s, List<Link> collected) {
        StringBuilder out = new StringBuilder(s.length());
        int n = s.length(), i = 0, close = -1, paren = -1;
        while (i < n) {
            char c = s.charAt(i);
            boolean image = c == '!' && i + 1 < n && s.charAt(i + 1) == '[';
            int open = c == '[' ? i : image ? i + 1 : -1;
            if (open >= 0) {
                if (close <= open) {
                    close = open + 1; while (close < n && s.charAt(close) != ']' && s.charAt(close) != '\n') close++;
                    paren = -1;
                    if (close + 1 < n && s.charAt(close) == ']' && s.charAt(close + 1) == '(') {
                        int p = close + 2, depth = 0;
                        while (p < n && s.charAt(p) != '\n') {
                            char pc = s.charAt(p);
                            if (pc == '(') depth++;
                            else if (pc == ')') { if (depth == 0) break; depth--; }
                            p++;
                        }
                        if (p < n && s.charAt(p) == ')') paren = p;
                    }
                }
                if (paren >= 0 && close > open + 1) {
                    String label = s.substring(open + 1, close);
                    String target = s.substring(close + 2, paren).trim();
                    String site = image ? null : safeSite(target);
                    out.append(label);
                    if (site != null) {
                        if (!labelNamesSite(label, site)) out.append(" (").append(site).append(')');
                        if (collected != null) collected.add(new Link(stripMarks(label), target, site));
                    }
                    i = paren + 1; close = -1; continue;
                }
            }
            out.append(c); i++;
        }
        return out.toString();
    }

    private static String stripMarks(String label) {
        String clean = label.replace("**", "").replace("__", "").replace("`", "").trim();
        return clean.isEmpty() ? label.trim() : clean;
    }

    private static boolean labelNamesSite(String label, String site) {
        String clean = stripMarks(label).toLowerCase(Locale.ROOT);
        if (clean.startsWith("https://")) clean = clean.substring(8);
        else if (clean.startsWith("http://")) clean = clean.substring(7);
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        if (clean.startsWith("www.")) clean = clean.substring(4);
        return clean.equals(site);
    }

    /**
     * Scans for bare http(s):// URLs in one linear pass: safe ones display as their site name and are recorded in
     * {@code collected}; any other address is shown as written and not kept as a link.
     */
    private static String sanitizeBareUrls(String s, List<Link> collected) {
        int n = s.length(), idx = findScheme(s, 0);
        if (idx < 0) return s;
        StringBuilder out = new StringBuilder(n);
        int cursor = 0;
        while (idx >= 0) {
            out.append(s, cursor, idx);
            int end = idx;
            while (end < n) {
                char c = s.charAt(end);
                if (Character.isWhitespace(c) || c == '<' || c == '>' || c == '"' || c == '\'' || c == '`') break;
                end++;
            }
            int trimEnd = end;
            while (trimEnd > idx) {
                char last = s.charAt(trimEnd - 1);
                if (last == '.' || last == ',' || last == ';' || last == ':' || last == '!' || last == '?' || last == ')' || last == ']' || last == '}') trimEnd--;
                else break;
            }
            String candidate = s.substring(idx, trimEnd);
            String site = safeSite(candidate);
            if (site != null) {
                out.append(site);
                if (collected != null) collected.add(new Link(site, candidate, site));
            } else {
                // Local, numeric or odd addresses stay exactly as the Bot wrote them, and are never offered as a link.
                out.append(candidate);
            }
            out.append(s, trimEnd, end);
            cursor = end;
            idx = findScheme(s, cursor);
        }
        out.append(s, cursor, n);
        return out.toString();
    }

    private static int findScheme(String s, int from) {
        int n = s.length();
        for (int i = from; i + 7 <= n; i++) {
            char c = s.charAt(i);
            if (c != 'h' && c != 'H') continue;
            if (s.regionMatches(true, i, "https://", 0, 8) || s.regionMatches(true, i, "http://", 0, 7)) {
                if (i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1))) return i;
            }
        }
        return -1;
    }

    /**
     * Converts simple Markdown pipe tables into readable lines (e.g. "Oct 10: NT$3,430" for 2-column tables,
     * "ANA · Date: Oct 10 · Price: $420" for wider tables), leaving code blocks and non-table pipes untouched.
     */
    static String tables(String value) {
        if (value == null || value.indexOf('|') < 0) return value == null ? "" : value;
        String[] lines = value.split("\n", -1);
        StringBuilder out = new StringBuilder(value.length());
        boolean inFence = false;
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            if (isFenceLine(line)) {
                inFence = !inFence;
                appendLine(out, line);
                i++;
                continue;
            }
            if (!inFence && i + 1 < lines.length && isSeparatorLine(lines[i + 1])) {
                List<String> headers = splitTableRow(line);
                List<String> sep = splitTableRow(lines[i + 1]);
                if (headers.size() >= 2 && sep.size() >= 2) {
                    int rowStart = i + 2, rowEnd = rowStart;
                    while (rowEnd < lines.length && !lines[rowEnd].trim().isEmpty() && !isFenceLine(lines[rowEnd]) && lines[rowEnd].indexOf('|') >= 0) {
                        rowEnd++;
                    }
                    if (rowEnd == rowStart) {
                        String joined = joinNonEmpty(headers, " · ");
                        if (!joined.isEmpty()) appendLine(out, joined);
                    } else {
                        for (int r = rowStart; r < rowEnd; r++) {
                            String formatted = formatTableRow(headers, splitTableRow(lines[r]));
                            if (!formatted.isEmpty()) appendLine(out, formatted);
                        }
                    }
                    i = rowEnd;
                    continue;
                }
            }
            appendLine(out, line);
            i++;
        }
        return out.toString();
    }

    private static void appendLine(StringBuilder out, String line) {
        if (out.length() > 0) out.append('\n');
        out.append(line);
    }

    private static boolean isFenceLine(String line) {
        int i = 0, n = line.length();
        while (i < n && i < 32 && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) i++;
        return i + 3 <= n && line.charAt(i) == '`' && line.charAt(i + 1) == '`' && line.charAt(i + 2) == '`';
    }

    private static boolean isSeparatorLine(String line) {
        if (line.indexOf('|') < 0 || line.indexOf('-') < 0) return false;
        List<String> cells = splitTableRow(line);
        if (cells.size() < 2) return false;
        for (String cell : cells) {
            if (cell.isEmpty()) return false;
            int start = 0, end = cell.length();
            if (cell.charAt(start) == ':') start++;
            if (end > start && cell.charAt(end - 1) == ':') end--;
            if (end <= start) return false;
            for (int k = start; k < end; k++) if (cell.charAt(k) != '-') return false;
        }
        return true;
    }

    private static List<String> splitTableRow(String line) {
        String trimmed = line.trim();
        int start = trimmed.startsWith("|") ? 1 : 0;
        int end = trimmed.endsWith("|") && !isEscapedPipe(trimmed, trimmed.length() - 1) ? trimmed.length() - 1 : trimmed.length();
        if (end <= start) return Collections.emptyList();
        ArrayList<String> cells = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = start; i < end; i++) {
            char c = trimmed.charAt(i);
            if (c == '\\' && i + 1 < end && trimmed.charAt(i + 1) == '|') { cur.append('|'); i++; continue; }
            if (c == '|') { cells.add(cur.toString().trim()); cur.setLength(0); continue; }
            cur.append(c);
        }
        cells.add(cur.toString().trim());
        return cells;
    }

    private static boolean isEscapedPipe(String s, int pos) {
        int slashes = 0;
        for (int i = pos - 1; i >= 0 && s.charAt(i) == '\\'; i--) slashes++;
        return (slashes & 1) == 1;
    }

    private static String formatTableRow(List<String> headers, List<String> cells) {
        if (cells.isEmpty()) return "";
        if (cells.size() == 2 && headers.size() == 2) {
            String a = cells.get(0), b = cells.get(1);
            if (a.isEmpty()) return b;
            if (b.isEmpty()) return a;
            return a + ": " + b;
        }
        ArrayList<String> parts = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            String val = cells.get(i);
            if (val.isEmpty()) continue;
            if (i == 0) { parts.add(val); continue; }
            String head = i < headers.size() ? headers.get(i) : "";
            parts.add(head.isEmpty() ? val : head + ": " + val);
        }
        return joinNonEmpty(parts, " · ");
    }

    private static String joinNonEmpty(List<String> items, String sep) {
        StringBuilder out = new StringBuilder();
        for (String item : items) {
            if (item == null || item.isEmpty()) continue;
            if (out.length() > 0) out.append(sep);
            out.append(item);
        }
        return out.toString();
    }

    /** The text split where sentenceAt splits it; a sentence still arriving is the last one. */
    static List<String> sentences(String value) {
        ArrayList<String> parts = new ArrayList<>();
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
