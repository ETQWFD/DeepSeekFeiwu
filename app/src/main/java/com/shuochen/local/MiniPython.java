package com.shuochen.local;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 应用内轻量 Python 沙箱：只支持 print、变量、四则运算、字符串、列表、range 循环和 if。
 * 不支持 import、第三方库、文件/网络/系统调用；高级脚本请走终端里的完整 Python。
 * 这样既能真实运行小工具，又不会让 AI 生成的代码直接碰系统。
 */
final class MiniPython {

    static final class Result {
        boolean ok;
        String output = "";
        String error = "";
    }

    private static final class PyError extends Exception {
        PyError(String m) { super(m); }
    }

    private static final class Line {
        int indent;
        String text;
        Line(int indent, String text) { this.indent = indent; this.text = text; }
    }

    private static final int MAX_OUTPUT = 20000;
    private static final int MAX_STEPS = 5000;

    private MiniPython() {}

    static Result run(String code) {
        Result r = new Result();
        StringBuilder out = new StringBuilder();
        Map<String, Object> vars = new LinkedHashMap<>();
        int[] steps = {0};
        try {
            List<Line> lines = parseLines(code == null ? "" : code);
            execBlock(lines, 0, lines.size(), vars, out, steps);
            r.ok = true;
        } catch (PyError e) {
            r.ok = false;
            r.error = e.getMessage();
        } catch (Throwable e) {
            r.ok = false;
            r.error = "运行失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        r.output = out.toString();
        if (r.output.length() > MAX_OUTPUT) r.output = r.output.substring(0, MAX_OUTPUT) + "\n…(输出过长已截断)";
        return r;
    }

    private static List<Line> parseLines(String code) {
        List<Line> out = new ArrayList<>();
        for (String raw : code.replace("\r", "").split("\n", -1)) {
            int indent = 0;
            int i = 0;
            while (i < raw.length() && (raw.charAt(i) == ' ' || raw.charAt(i) == '\t')) {
                indent += raw.charAt(i) == '\t' ? 4 : 1;
                i++;
            }
            String text = stripComment(raw.substring(i)).trim();
            out.add(new Line(indent, text));
        }
        return out;
    }

    /** 去掉字符串外的 # 注释 */
    private static String stripComment(String s) {
        boolean sq = false, dq = false, esc = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (esc) { esc = false; continue; }
            if (c == '\\' && (sq || dq)) { esc = true; continue; }
            if (c == '\'' && !dq) sq = !sq;
            else if (c == '"' && !sq) dq = !dq;
            else if (c == '#' && !sq && !dq) return s.substring(0, i);
        }
        return s;
    }

    private static int execBlock(List<Line> lines, int i, int end, Map<String, Object> vars,
                                 StringBuilder out, int[] steps) throws PyError {
        while (i < end) {
            Line ln = lines.get(i);
            if (ln.text.isEmpty()) { i++; continue; }
            if (++steps[0] > MAX_STEPS) throw new PyError("循环或语句过多，已停止（上限 " + MAX_STEPS + " 步）");
            String t = ln.text;
            if (t.startsWith("for ") && t.endsWith(":")) {
                int j = i + 1;
                while (j < end && (lines.get(j).text.isEmpty() || lines.get(j).indent > ln.indent)) j++;
                String head = t.substring(4, t.length() - 1).trim();
                int in = head.indexOf(" in ");
                if (in <= 0) throw new PyError("for 语法应写成：for i in range(5):");
                String var = head.substring(0, in).trim();
                if (!var.matches("[A-Za-z_]\\w*")) throw new PyError("for 变量名不合法：" + var);
                List<Object> seq = toList(eval(head.substring(in + 4), vars));
                if (seq.size() > 1000) throw new PyError("range/列表超过 1000 项，已停止");
                for (Object v : seq) {
                    vars.put(var, v);
                    execBlock(lines, i + 1, j, vars, out, steps);
                }
                i = j;
                continue;
            }
            if (t.startsWith("if ") && t.endsWith(":")) {
                int j = i + 1;
                while (j < end && (lines.get(j).text.isEmpty() || lines.get(j).indent > ln.indent)) j++;
                boolean yes = truthy(eval(t.substring(3, t.length() - 1), vars));
                if (yes) execBlock(lines, i + 1, j, vars, out, steps);
                // 可选的 else：同一缩进、紧跟在 if 块之后
                int k = j;
                while (k < end && lines.get(k).text.isEmpty()) k++;
                if (k < end && "else:".equals(lines.get(k).text) && lines.get(k).indent == ln.indent) {
                    int m = k + 1;
                    while (m < end && (lines.get(m).text.isEmpty() || lines.get(m).indent > ln.indent)) m++;
                    if (!yes) execBlock(lines, k + 1, m, vars, out, steps);
                    i = m;
                } else i = j;
                continue;
            }
            if (t.startsWith("while ") || t.startsWith("def ") || t.startsWith("class ")
                    || t.startsWith("import ") || t.startsWith("from ") || t.startsWith("try:")
                    || t.startsWith("with ")) {
                throw new PyError("内置 Python 沙箱只支持 print、变量、四则运算、列表、range 循环和 if；"
                        + "import/函数/类/文件/网络等高级语法请用终端里的完整 Python");
            }
            if ("else:".equals(t) || t.startsWith("elif ")) throw new PyError("elif/else 必须紧跟在 if 块之后");
            execSimple(t, vars, out);
            i++;
        }
        return i;
    }

    private static void execSimple(String t, Map<String, Object> vars, StringBuilder out) throws PyError {
        if ("pass".equals(t) || "break".equals(t) || "continue".equals(t)) return;
        Matcher pm = Pattern.compile("^print\\s*\\((.*)\\)$", Pattern.DOTALL).matcher(t);
        if (pm.matches()) {
            String args = pm.group(1).trim();
            List<String> parts = splitTop(args, ',');
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < parts.size(); i++) {
                String a = parts.get(i).trim();
                if (a.startsWith("sep=") || a.startsWith("end=")) continue;
                if (line.length() > 0) line.append(' ');
                line.append(display(eval(a, vars)));
            }
            out.append(line).append('\n');
            if (out.length() > MAX_OUTPUT * 2) throw new PyError("输出过多，已停止");
            return;
        }
        Matcher am = Pattern.compile("^([A-Za-z_]\\w*)\\s*=\\s*(.+)$").matcher(t);
        if (am.matches() && !t.contains("==")) {
            vars.put(am.group(1), eval(am.group(2), vars));
            return;
        }
        // 单独表达式也允许，结果不打印（与 Python 交互式不同，脚本里本来就不输出）
        eval(t, vars);
    }

    // ================= 表达式解析 =================

    private static Object eval(String expr, Map<String, Object> vars) throws PyError {
        if (expr == null || expr.trim().isEmpty()) return "";
        Parser p = new Parser(expr, vars);
        Object v = p.parseComparison();
        p.skip();
        if (!p.eof()) throw new PyError("无法解析表达式：" + expr);
        return v;
    }

    private static final class Parser {
        final List<Tok> ts = new ArrayList<>();
        int pos = 0;
        final Map<String, Object> vars;

        Parser(String s, Map<String, Object> vars) throws PyError {
            this.vars = vars;
            tokenize(s);
        }

        boolean eof() { return pos >= ts.size() || ts.get(pos).type == T.EOF; }
        void skip() { while (!eof() && ts.get(pos).type == T.SPACE) pos++; }

        Tok peek() { skip(); return pos < ts.size() ? ts.get(pos) : new Tok(T.EOF, ""); }
        Tok next() { skip(); return pos < ts.size() ? ts.get(pos++) : new Tok(T.EOF, ""); }
        boolean eat(String op) { if (peek().type == T.OP && peek().text.equals(op)) { pos++; return true; } return false; }

        Object parseComparison() throws PyError {
            Object l = parseAdd();
            while (true) {
                Tok t = peek();
                if (t.type != T.OP) break;
                String op = t.text;
                if (!("==".equals(op) || "!=".equals(op) || "<".equals(op) || ">".equals(op)
                        || "<=".equals(op) || ">=".equals(op))) break;
                pos++;
                Object r = parseAdd();
                int c = compare(l, r);
                l = "==".equals(op) ? c == 0 : "!=".equals(op) ? c != 0 : "<".equals(op) ? c < 0
                        : ">".equals(op) ? c > 0 : "<=".equals(op) ? c <= 0 : c >= 0;
            }
            return l;
        }

        Object parseAdd() throws PyError {
            Object l = parseMul();
            while (true) {
                if (eat("+")) {
                    Object r = parseMul();
                    if (l instanceof String || r instanceof String) l = display(l) + display(r);
                    else l = num(l) + num(r);
                } else if (eat("-")) {
                    l = num(l) - num(parseMul());
                } else break;
            }
            return l;
        }

        Object parseMul() throws PyError {
            Object l = parseUnary();
            while (true) {
                if (eat("*")) {
                    Object r = parseUnary();
                    if (l instanceof String && r instanceof Number) {
                        int n = (int) num(r);
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < Math.min(1000, Math.max(0, n)); i++) sb.append(l);
                        l = sb.toString();
                    } else if (r instanceof String && l instanceof Number) {
                        int n = (int) num(l);
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < Math.min(1000, Math.max(0, n)); i++) sb.append(r);
                        l = sb.toString();
                    } else l = num(l) * num(r);
                } else if (eat("/")) {
                    double d = num(parseUnary());
                    if (d == 0) throw new PyError("除以 0");
                    l = num(l) / d;
                } else if (eat("//")) {
                    double d = num(parseUnary());
                    if (d == 0) throw new PyError("除以 0");
                    l = Math.floor(num(l) / d);
                } else if (eat("%")) {
                    double d = num(parseUnary());
                    if (d == 0) throw new PyError("除以 0");
                    l = num(l) % d;
                } else break;
            }
            return l;
        }

        Object parseUnary() throws PyError {
            if (eat("-")) return -num(parseUnary());
            if (eat("+")) return num(parseUnary());
            Tok t = peek();
            if (t.type == T.ID && "not".equals(t.text)) { pos++; return !truthy(parseUnary()); }
            return parsePower();
        }

        Object parsePower() throws PyError {
            Object l = parsePrimary();
            if (eat("**")) return Math.pow(num(l), num(parseUnary()));
            return l;
        }

        Object parsePrimary() throws PyError {
            Tok t = next();
            if (t.type == T.NUM) return Double.parseDouble(t.text);
            if (t.type == T.STR) return t.text;
            if (t.type == T.FSTR) return interpolate(t.text);
            if (t.type == T.OP && "(".equals(t.text)) {
                Object v = parseComparison();
                if (!eat(")")) throw new PyError("缺少右括号");
                return v;
            }
            if (t.type == T.OP && "[".equals(t.text)) {
                List<Object> list = new ArrayList<>();
                if (!eat("]")) {
                    do {
                        list.add(parseComparison());
                    } while (eat(","));
                    if (!eat("]")) throw new PyError("列表缺少右方括号");
                }
                return list;
            }
            if (t.type == T.ID) {
                String name = t.text;
                if ("True".equals(name) || "true".equals(name)) return true;
                if ("False".equals(name) || "false".equals(name)) return false;
                if ("None".equals(name) || "none".equals(name)) return "";
                if (peek().type == T.OP && "(".equals(peek().text)) {
                    pos++;
                    List<Object> args = new ArrayList<>();
                    if (!eat(")")) {
                        do {
                            args.add(parseComparison());
                        } while (eat(","));
                        if (!eat(")")) throw new PyError("函数调用缺少右括号");
                    }
                    return call(name, args);
                }
                if (vars.containsKey(name)) return vars.get(name);
                throw new PyError("未定义的变量：" + name);
            }
            throw new PyError("表达式语法错误：" + t.text);
        }

        String interpolate(String s) throws PyError {
            Matcher m = Pattern.compile("\\{([^{}]+)\\}").matcher(s);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                Object v = eval(m.group(1), vars);
                m.appendReplacement(sb, Matcher.quoteReplacement(display(v)));
            }
            m.appendTail(sb);
            return sb.toString();
        }

        void tokenize(String s) throws PyError {
            int i = 0;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (Character.isWhitespace(c)) { i++; continue; }
                if (c == '\'' || c == '"') {
                    int[] end = {i};
                    String v = readString(s, i, end);
                    ts.add(new Tok(T.STR, v));
                    i = end[0];
                    continue;
                }
                if ((c == 'f' || c == 'F') && i + 1 < s.length()
                        && (s.charAt(i + 1) == '\'' || s.charAt(i + 1) == '"')) {
                    int[] end = {i + 1};
                    String v = readString(s, i + 1, end);
                    ts.add(new Tok(T.FSTR, v));
                    i = end[0];
                    continue;
                }
                if (Character.isDigit(c) || (c == '.' && i + 1 < s.length() && Character.isDigit(s.charAt(i + 1)))) {
                    int j = i;
                    while (j < s.length() && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '.')) j++;
                    ts.add(new Tok(T.NUM, s.substring(i, j)));
                    i = j;
                    continue;
                }
                if (Character.isLetter(c) || c == '_') {
                    int j = i + 1;
                    while (j < s.length() && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
                    ts.add(new Tok(T.ID, s.substring(i, j)));
                    i = j;
                    continue;
                }
                String two = i + 1 < s.length() ? s.substring(i, i + 2) : "";
                if ("**".equals(two) || "//".equals(two) || "==".equals(two) || "!=".equals(two)
                        || "<=".equals(two) || ">=".equals(two)) {
                    ts.add(new Tok(T.OP, two));
                    i += 2;
                } else if ("+-*/%(),[]<>=".indexOf(c) >= 0) {
                    ts.add(new Tok(T.OP, String.valueOf(c)));
                    i++;
                } else {
                    throw new PyError("不支持的字符：" + c);
                }
            }
        }

        String readString(String s, int start, int[] end) throws PyError {
            char q = s.charAt(start);
            StringBuilder sb = new StringBuilder();
            int i = start + 1;
            boolean esc = false;
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (esc) {
                    if (c == 'n') sb.append('\n');
                    else if (c == 't') sb.append('\t');
                    else if (c == 'r') sb.append('\r');
                    else sb.append(c);
                    esc = false;
                } else if (c == '\\') esc = true;
                else if (c == q) { end[0] = i; return sb.toString(); }
                else sb.append(c);
            }
            throw new PyError("字符串缺少结束引号");
        }

        Object call(String name, List<Object> a) throws PyError {
            switch (name) {
                case "len": return (double) (a.isEmpty() ? 0 : length(a.get(0)));
                case "str": return display(a.isEmpty() ? "" : a.get(0));
                case "int": return a.isEmpty() ? 0.0 : (double) (long) num(a.get(0));
                case "float": return a.isEmpty() ? 0.0 : num(a.get(0));
                case "abs": return a.isEmpty() ? 0.0 : Math.abs(num(a.get(0)));
                case "round": {
                    if (a.isEmpty()) return 0.0;
                    if (a.size() == 1) return (double) Math.round(num(a.get(0)));
                    double p = Math.pow(10, (int) num(a.get(1)));
                    return Math.round(num(a.get(0)) * p) / p;
                }
                case "bool": return !a.isEmpty() && truthy(a.get(0));
                case "min": return minMax(a, true);
                case "max": return minMax(a, false);
                case "sum": {
                    if (a.isEmpty()) return 0.0;
                    double s = 0;
                    for (Object x : toList(a.get(0))) s += num(x);
                    return s;
                }
                case "range": {
                    List<Object> list = new ArrayList<>();
                    double start = 0, stop = 0, step = 1;
                    if (a.size() == 1) stop = num(a.get(0));
                    else if (a.size() >= 2) { start = num(a.get(0)); stop = num(a.get(1)); }
                    if (a.size() >= 3) step = num(a.get(2));
                    if (step == 0) throw new PyError("range 的步长不能为 0");
                    int guard = 0;
                    for (double v = start; step > 0 ? v < stop : v > stop; v += step) {
                        list.add(v);
                        if (++guard > 1000) break;
                    }
                    return list;
                }
                default: throw new PyError("沙箱不支持函数：" + name + "()；只支持 len/str/int/float/abs/round/min/max/sum/range");
            }
        }

        Object minMax(List<Object> a, boolean min) throws PyError {
            List<Object> list = a.size() == 1 ? toList(a.get(0)) : a;
            if (list.isEmpty()) return 0.0;
            double v = num(list.get(0));
            for (Object x : list) v = min ? Math.min(v, num(x)) : Math.max(v, num(x));
            return v;
        }
    }

    private static int length(Object v) throws PyError {
        if (v instanceof String) return ((String) v).length();
        if (v instanceof List) return ((List<?>) v).size();
        throw new PyError("len() 只支持字符串和列表");
    }

    private static List<Object> toList(Object v) throws PyError {
        if (v instanceof List) return (List<Object>) v;
        if (v instanceof String) {
            List<Object> out = new ArrayList<>();
            for (char c : ((String) v).toCharArray()) out.add(String.valueOf(c));
            return out;
        }
        throw new PyError("这里需要一个列表或 range()");
    }

    private static List<String> splitTop(String s, char sep) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        boolean sq = false, dq = false, esc = false;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (esc) { cur.append(c); esc = false; continue; }
            if (c == '\\' && (sq || dq)) { cur.append(c); esc = true; continue; }
            if (c == '\'' && !dq) sq = !sq;
            else if (c == '"' && !sq) dq = !dq;
            if (!sq && !dq) {
                if (c == '(' || c == '[') depth++;
                if (c == ')' || c == ']') depth--;
                if (c == sep && depth == 0) { out.add(cur.toString()); cur.setLength(0); continue; }
            }
            cur.append(c);
        }
        out.add(cur.toString());
        return out;
    }

    private static boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).doubleValue() != 0;
        if (v instanceof String) return !((String) v).isEmpty();
        if (v instanceof List) return !((List<?>) v).isEmpty();
        return true;
    }

    private static int compare(Object a, Object b) throws PyError {
        if (a instanceof Number && b instanceof Number) return Double.compare(num(a), num(b));
        return display(a).compareTo(display(b));
    }

    private static double num(Object v) throws PyError {
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        if (v instanceof String) {
            try { return Double.parseDouble(((String) v).trim()); }
            catch (Exception e) { throw new PyError("不能把字符串转成数字：" + v); }
        }
        throw new PyError("这里需要数字");
    }

    private static String display(Object v) {
        if (v == null) return "";
        if (v instanceof Boolean) return ((Boolean) v) ? "True" : "False";
        if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (d == Math.rint(d) && !Double.isInfinite(d)) return String.valueOf((long) d);
            return String.format(Locale.CHINA, "%.6f", d).replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        if (v instanceof List) {
            StringBuilder sb = new StringBuilder("[");
            List<?> list = (List<?>) v;
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(", ");
                Object x = list.get(i);
                sb.append(x instanceof String ? "'" + x + "'" : display(x));
            }
            return sb.append(']').toString();
        }
        return String.valueOf(v);
    }

    private enum T { NUM, STR, FSTR, ID, OP, SPACE, EOF }

    private static final class Tok {
        final T type;
        final String text;
        Tok(T type, String text) { this.type = type; this.text = text; }
    }
}
