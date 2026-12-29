package io.github.treetrail.jsonpath.internal;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Parser for the I-Regexp grammar (RFC 9485, section 3). It reads every expression to its end, without
 * recursion, before it applies the limit on nested groups, so that an invalid expression is reported as
 * invalid even if it also exceeds the limit.
 */
final class RegexParser {
    private final String source;
    private int pos;

    RegexParser(String source) {
        this.source = source;
    }

    /**
     * Parses the expression.
     *
     * @throws InvalidRegexp if it is not a valid I-Regexp
     * @throws RegexTooLargeException if it is valid, but nests more than {@link IRegexp#MAX_NESTING} groups
     */
    RegexTree parse() {
        Deque<Group> enclosing = new ArrayDeque<>();
        Group group = new Group();
        boolean tooDeep = false;
        while (pos < source.length()) {
            int c = next();
            switch (c) {
                case '(' -> {
                    enclosing.push(group);
                    tooDeep |= enclosing.size() > IRegexp.MAX_NESTING;
                    group = new Group();
                }
                case ')' -> {
                    if (enclosing.isEmpty()) {
                        throw new InvalidRegexp();
                    }
                    RegexTree inner = group.tree();
                    group = enclosing.pop();
                    group.add(quantified(inner));
                }
                case '|' -> group.startBranch();
                default -> group.add(quantified(atom(c)));
            }
        }
        if (!enclosing.isEmpty()) {
            throw new InvalidRegexp();
        }
        if (tooDeep) {
            throw new RegexTooLargeException(IRegexp.MAX_NESTING + " nested groups");
        }
        return group.tree();
    }

    /** The branches of a group, or of the whole expression, read so far. */
    private static final class Group {
        private final List<RegexTree> branches = new ArrayList<>();
        private List<RegexTree> pieces = new ArrayList<>();

        void add(RegexTree piece) {
            pieces.add(piece);
        }

        void startBranch() {
            branches.add(branch());
            pieces = new ArrayList<>();
        }

        RegexTree tree() {
            if (branches.isEmpty()) {
                return branch();
            }
            branches.add(branch());
            return new RegexTree.Alternation(branches);
        }

        private RegexTree branch() {
            return pieces.size() == 1 ? pieces.get(0) : new RegexTree.Sequence(pieces);
        }
    }

    /** Parses the quantifier after an atom, if there is one. */
    private RegexTree quantified(RegexTree atom) {
        int c = peek();
        if (c == '*') {
            pos++;
            return new RegexTree.Repeat(atom, 0, -1);
        }
        if (c == '+') {
            pos++;
            return new RegexTree.Repeat(atom, 1, -1);
        }
        if (c == '?') {
            pos++;
            return new RegexTree.Repeat(atom, 0, 1);
        }
        if (c == '{') {
            pos++;
            String min = quantity();
            String max = min;
            if (peek() == ',') {
                pos++;
                max = peek() == '}' ? null : quantity();
                if (max != null && isLess(max, min)) {
                    throw new InvalidRegexp();
                }
            }
            expect('}');
            return new RegexTree.Repeat(atom, toInt(min), max == null ? -1 : toInt(max));
        }
        return atom;
    }

    /** Returns the digits at the current position without leading zeros, so the empty string for zero. */
    private String quantity() {
        int start = pos;
        while (peek() == '0') {
            pos++;
        }
        int significant = pos;
        while (peek() >= '0' && peek() <= '9') {
            pos++;
        }
        if (start == pos) {
            throw new InvalidRegexp();
        }
        return source.substring(significant, pos);
    }

    /** Compares two quantities as digits: they can be too long to convert, and come from documents. */
    private static boolean isLess(String a, String b) {
        return a.length() == b.length() ? a.compareTo(b) < 0 : a.length() < b.length();
    }

    /**
     * Returns a quantity as an int, or the largest int for greater ones. That makes no difference: so many
     * repetitions exceed {@link IRegexp#MAX_PROGRAM_SIZE}, unless they repeat nothing.
     */
    private static int toInt(String quantity) {
        if (quantity.isEmpty()) {
            return 0;
        }
        return quantity.length() > 10 ? Integer.MAX_VALUE : (int) Math.min(Integer.MAX_VALUE, Long.parseLong(quantity));
    }

    /** Parses an atom other than a group, after its first character. */
    private RegexTree atom(int c) {
        switch (c) {
            case '.' -> {
                // I-Regexp '.' matches any character except line feed and carriage return.
                return new RegexTree.Chars(CharSet.ranges(true, new int[] {'\n', '\n', '\r', '\r'}));
            }
            case '\\' -> {
                return new RegexTree.Chars(escape());
            }
            case '[' -> {
                return new RegexTree.Chars(charClass());
            }
            default -> {
                if (!isNormalChar(c)) {
                    throw new InvalidRegexp();
                }
                return new RegexTree.Chars(CharSet.single(c));
            }
        }
    }

    private static boolean isNormalChar(int c) {
        return (c <= 0x27)
                || c == ','
                || c == '-'
                || (c >= 0x2F && c <= 0x3E)
                || (c >= 0x40 && c <= 0x5A)
                || (c >= 0x5E && c <= 0x7A)
                || (c >= 0x7E && c <= 0xD7FF)
                || (c >= 0xE000 && c <= 0x10FFFF);
    }

    /** Parses an escape after the backslash: a single character or a category. */
    private CharSet escape() {
        int c = next();
        if (c == 'p' || c == 'P') {
            return CharSet.category(category(), c == 'P');
        }
        return CharSet.single(singleCharEscape(c));
    }

    private static int singleCharEscape(int c) {
        return switch (c) {
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case '(', ')', '*', '+', '-', '.', '?', '[', '\\', ']', '^', '{', '|', '}' -> c;
            default -> throw new InvalidRegexp();
        };
    }

    private long category() {
        expect('{');
        int start = pos;
        while (pos < source.length() && source.charAt(pos) != '}') {
            pos++;
        }
        String name = source.substring(start, pos);
        expect('}');
        Long mask = CharSet.CATEGORIES.get(name);
        if (mask == null) {
            throw new InvalidRegexp();
        }
        return mask;
    }

    private CharSet charClass() {
        boolean negated = false;
        if (peek() == '^') {
            pos++;
            negated = true;
        }
        CharSet.Builder builder = new CharSet.Builder(negated);
        boolean first = true;
        while (true) {
            int c = peek();
            if (c == ']' && !first) {
                pos++;
                return builder.build();
            }
            if (c == '-') {
                pos++;
                if (first || peek() == ']') {
                    // A literal '-' is only allowed first or last.
                    builder.range('-', '-');
                    first = false;
                    continue;
                }
                throw new InvalidRegexp();
            }
            classItem(builder);
            first = false;
        }
    }

    private void classItem(CharSet.Builder builder) {
        int c = next();
        if (c == '\\') {
            int e = next();
            if (e == 'p' || e == 'P') {
                builder.category(category(), e == 'P');
                return;
            }
            rangeFrom(singleCharEscape(e), builder);
            return;
        }
        rangeFrom(classChar(c), builder);
    }

    private void rangeFrom(int lo, CharSet.Builder builder) {
        if (peek() == '-' && pos + 1 < source.length() && source.charAt(pos + 1) != ']') {
            pos++;
            int c = next();
            int hi = c == '\\' ? singleCharEscape(next()) : classChar(c);
            if (hi < lo) {
                throw new InvalidRegexp();
            }
            builder.range(lo, hi);
        } else {
            builder.range(lo, lo);
        }
    }

    private static int classChar(int c) {
        if (c == '-' || c == '[' || c == ']') {
            throw new InvalidRegexp();
        }
        return c;
    }

    private int peek() {
        return pos < source.length() ? source.codePointAt(pos) : -1;
    }

    private int next() {
        if (pos >= source.length()) {
            throw new InvalidRegexp();
        }
        int c = source.codePointAt(pos);
        if (Character.isSurrogate(source.charAt(pos)) && Character.charCount(c) == 1) {
            throw new InvalidRegexp();
        }
        pos += Character.charCount(c);
        return c;
    }

    private void expect(int c) {
        if (next() != c) {
            throw new InvalidRegexp();
        }
    }
}
