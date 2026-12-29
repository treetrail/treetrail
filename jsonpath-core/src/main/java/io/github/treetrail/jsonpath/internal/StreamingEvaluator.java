package io.github.treetrail.jsonpath.internal;

import io.github.treetrail.jsonpath.EvaluationLimits;
import io.github.treetrail.jsonpath.JsonKind;
import io.github.treetrail.jsonpath.JsonModel;
import io.github.treetrail.jsonpath.JsonPathEvaluationException;
import io.github.treetrail.jsonpath.JsonPathLimitExceededException;
import io.github.treetrail.jsonpath.internal.Ast.And;
import io.github.treetrail.jsonpath.internal.Ast.Argument;
import io.github.treetrail.jsonpath.internal.Ast.Comparison;
import io.github.treetrail.jsonpath.internal.Ast.Filter;
import io.github.treetrail.jsonpath.internal.Ast.FunctionCall;
import io.github.treetrail.jsonpath.internal.Ast.Index;
import io.github.treetrail.jsonpath.internal.Ast.Name;
import io.github.treetrail.jsonpath.internal.Ast.Not;
import io.github.treetrail.jsonpath.internal.Ast.Or;
import io.github.treetrail.jsonpath.internal.Ast.Paren;
import io.github.treetrail.jsonpath.internal.Ast.Query;
import io.github.treetrail.jsonpath.internal.Ast.QueryOperand;
import io.github.treetrail.jsonpath.internal.Ast.Segment;
import io.github.treetrail.jsonpath.internal.Ast.Selector;
import io.github.treetrail.jsonpath.internal.Ast.Slice;
import io.github.treetrail.jsonpath.internal.Ast.Test;
import io.github.treetrail.jsonpath.internal.Ast.Wildcard;
import io.github.treetrail.jsonpath.streaming.Buffering;
import io.github.treetrail.jsonpath.streaming.JsonEvents;
import io.github.treetrail.jsonpath.streaming.JsonEvents.Event;
import io.github.treetrail.jsonpath.streaming.NodeCounter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Runs a query over the events of a JSON reader and finds the selected nodes in document order.
 *
 * <p>The evaluator runs the query as an automaton. Each node it reaches carries {@link Item}s: "the route from the root to
 * this node has passed the first {@code index} segments", with the number of such routes, so that a node selected twice
 * is found twice. A descendant segment keeps its item on every node below the node it starts from.
 *
 * <p>There are two ways to walk through the document, which apply the same rules:
 *
 * <ul>
 *   <li>Reading. The evaluator reads events only where items can still select something, and skips other values.
 *   <li>Walking through a value it holds as a tree. It lets the JSON library build a value if a filter tests it, if it is a
 *       match that cannot be reported yet, or if the caller asks for it. Matches inside it then come from the tree.
 * </ul>
 *
 * <p>So a filter is decided as soon as its item is created. Only an index or slice counted from the end of an array that is
 * still being read cannot be decided at once: its item depends on a {@link Decision}, made when the array is long enough
 * or ends. Matches wait in a queue, in document order, until their decisions are made. A match that depends on nothing
 * and has nothing before it is reported while the reader is at its first event.
 *
 * <p>Both walks use explicit stacks, so deep documents cannot overflow the call stack.
 */
public final class StreamingEvaluator {

    // ---- what a query has to hold ----

    /** Returns how much of a document a query has to hold. */
    public static Buffering buffering(Query query) {
        boolean some = false;
        for (Segment segment : query.segments()) {
            for (Selector selector : segment.selectors()) {
                if (selector instanceof Filter filter) {
                    if (containsAbsoluteQuery(filter.expr())) {
                        return Buffering.WHOLE_DOCUMENT;
                    }
                    some = true;
                } else if (selector instanceof Slice slice && needsWholeArray(slice)) {
                    return Buffering.WHOLE_DOCUMENT;
                } else {
                    some |= !decidedAtOnce(selector);
                }
            }
        }
        return some ? Buffering.BOUNDED : Buffering.NONE;
    }

    /**
     * Whether a selector other than a filter decides about a child when the reader reaches it, without the length of the
     * array. For a slice: start and end are not counted from the end, and the step is at least -1.
     */
    private static boolean decidedAtOnce(Selector selector) {
        if (selector instanceof Index index) {
            return index.index() >= 0;
        }
        if (selector instanceof Slice slice) {
            return (slice.start() == null || slice.start() >= 0)
                    && (slice.end() == null || slice.end() >= 0)
                    && (slice.step() == null || slice.step() >= -1);
        }
        return true;
    }

    /**
     * Whether a slice may need every element of an array: with a step below -1, a start counted from the end and an end
     * that does not bound the elements from below, the elements it selects depend on the length modulo the step.
     */
    private static boolean needsWholeArray(Slice slice) {
        return slice.step() != null
                && slice.step() < -1
                && (slice.start() == null || slice.start() < 0)
                && (slice.end() == null || slice.end() >= 0);
    }

    /** Whether an expression contains an absolute query, at any depth. The parser limits the recursion. */
    private static boolean containsAbsoluteQuery(Argument argument) {
        if (argument instanceof Or or) {
            return or.operands().stream().anyMatch(StreamingEvaluator::containsAbsoluteQuery);
        }
        if (argument instanceof And and) {
            return and.operands().stream().anyMatch(StreamingEvaluator::containsAbsoluteQuery);
        }
        if (argument instanceof Not not) {
            return containsAbsoluteQuery(not.operand());
        }
        if (argument instanceof Paren paren) {
            return containsAbsoluteQuery(paren.operand());
        }
        if (argument instanceof Comparison comparison) {
            return containsAbsoluteQuery(comparison.left()) || containsAbsoluteQuery(comparison.right());
        }
        if (argument instanceof Test test) {
            return containsAbsoluteQuery(test.operand());
        }
        if (argument instanceof FunctionCall call) {
            return call.arguments().stream().anyMatch(StreamingEvaluator::containsAbsoluteQuery);
        }
        if (argument instanceof QueryOperand operand) {
            Query query = operand.query();
            return query.absolute()
                    || query.segments().stream()
                            .flatMap(segment -> segment.selectors().stream())
                            .anyMatch(selector ->
                                    selector instanceof Filter filter && containsAbsoluteQuery(filter.expr()));
        }
        return false; // a literal
    }

    /** Whether an index or slice selects element {@code k} of an array of a length (RFC 9535, 2.3.3 and 2.3.4). */
    static boolean selects(Selector selector, long k, long length) {
        if (selector instanceof Index index) {
            return (index.index() >= 0 ? index.index() : length + index.index()) == k;
        }
        Slice slice = (Slice) selector;
        long step = slice.step() == null ? 1 : slice.step();
        if (step == 0) {
            return false;
        }
        long start = slice.start() != null ? slice.start() : (step >= 0 ? 0 : length - 1);
        long end = slice.end() != null ? slice.end() : (step >= 0 ? length : -length - 1);
        long nStart = start >= 0 ? start : length + start;
        long nEnd = end >= 0 ? end : length + end;
        if (step > 0) {
            long lower = Math.min(Math.max(nStart, 0), length);
            long upper = Math.min(Math.max(nEnd, 0), length);
            return lower <= k && k < upper && (k - lower) % step == 0;
        }
        long upper = Math.min(Math.max(nStart, -1), length - 1);
        long lower = Math.min(Math.max(nEnd, -1), length - 1);
        return lower < k && k <= upper && (upper - k) % -step == 0;
    }

    /**
     * The length from which on an index or slice that is not {@link #decidedAtOnce decided at once} decides the same for
     * element {@code k}, however long the array is: beyond the offsets counted from the end and, for a negative step, beyond
     * the start. Not defined for slices that {@link #needsWholeArray need the whole array}.
     */
    private static long threshold(Selector selector, long k) {
        if (selector instanceof Index index) {
            return k + 1 - index.index();
        }
        Slice slice = (Slice) selector;
        long threshold = k + 1;
        if (slice.start() != null && slice.start() < 0) {
            threshold -= slice.start();
        }
        if (slice.end() != null && slice.end() < 0) {
            threshold -= slice.end();
        }
        if (slice.step() != null && slice.step() < 0 && slice.start() != null && slice.start() >= 0) {
            threshold = Math.max(threshold, slice.start() + 1);
        }
        return threshold;
    }

    // ---- items and what they depend on ----

    /** Whether an index or slice counted from the end selects element {@code index} of the array being read. */
    private static final class Decision {

        static final Decision YES = new Decision(State.TRUE);
        static final Decision NO = new Decision(State.FALSE);

        final @Nullable Selector selector;
        final long index;
        final long threshold;
        State state;

        private Decision(State state) {
            this.selector = null;
            this.index = 0;
            this.threshold = 0;
            this.state = state;
        }

        Decision(Selector selector, long index) {
            this.selector = selector;
            this.index = index;
            this.threshold = threshold(selector, index);
            this.state = State.PENDING;
        }

        void decide(long length) {
            state = selects(Objects.requireNonNull(selector), index, length) ? State.TRUE : State.FALSE;
        }

        static Decision of(boolean selected) {
            return selected ? YES : NO;
        }
    }

    private enum State {
        PENDING,
        TRUE,
        FALSE
    }

    /** The decisions a route depends on, at most one per segment, as a linked list; null for a route without any. */
    private record Condition(Decision decision, @Nullable Condition next) {

        static State state(@Nullable Condition condition) {
            State result = State.TRUE;
            for (Condition c = condition; c != null; c = c.next) {
                State state = c.decision.state;
                if (state == State.FALSE) {
                    return State.FALSE;
                }
                if (state == State.PENDING) {
                    result = State.PENDING;
                }
            }
            return result;
        }
    }

    /**
     * {@code count} routes from the root to a node have passed the segments before {@code index}, if {@code condition}
     * holds. A {@code descendant} item stands for the descendant segment {@code index}: it applies to the node and is
     * passed on to all its children. An item that has passed all segments makes the node a match.
     */
    private static final class Item {

        static final Item[] NONE = {};

        final int index;
        final boolean descendant;
        final @Nullable Condition condition;
        final long count;

        Item(int index, boolean descendant, @Nullable Condition condition, long count) {
            this.index = index;
            this.descendant = descendant;
            this.condition = condition;
            this.count = count;
        }

        /**
         * Whether the items can be merged, whatever their counts. Conditions are compared by identity: each is created
         * once, for one item and one decision.
         */
        @Override
        @SuppressWarnings("ReferenceEquality")
        public boolean equals(@Nullable Object o) {
            return o instanceof Item other
                    && index == other.index
                    && descendant == other.descendant
                    && condition == other.condition;
        }

        @Override
        public int hashCode() {
            return (31 * index + (descendant ? 1 : 0)) * 31 + System.identityHashCode(condition);
        }
    }

    /**
     * Collects the items of one node; equal ones are merged. A node usually has a few items, which are searched in
     * order, but nested undecided indices can give it thousands, which are then found by hash.
     */
    private static final class Items {

        private static final int LINEAR = 8;

        private final List<Item> list = new ArrayList<>();
        /** The positions of the items in the list. */
        private @Nullable Map<Item, Integer> positions;

        void clear() {
            list.clear();
            positions = null;
        }

        void add(Item item) {
            int at = positions == null ? list.indexOf(item) : positions.getOrDefault(item, -1);
            if (at >= 0) {
                long count = saturatedAdd(list.get(at).count, item.count);
                list.set(at, new Item(item.index, item.descendant, item.condition, count));
                return;
            }
            list.add(item);
            if (positions != null) {
                positions.put(item, list.size() - 1);
            } else if (list.size() > LINEAR) {
                positions = new HashMap<>();
                for (int i = 0; i < list.size(); i++) {
                    positions.put(list.get(i), i);
                }
            }
        }

        /** Returns the items; if they are the parent's, as often below a descendant segment, in the same array. */
        @SuppressWarnings("ReferenceEquality")
        Item[] toArray(Item[] parent) {
            int size = list.size();
            if (size == 0) {
                return Item.NONE;
            }
            if (size == parent.length) {
                int same = 0;
                while (same < size && list.get(same) == parent[same]) {
                    same++;
                }
                if (same == size) {
                    return parent;
                }
            }
            return list.toArray(Item.NONE);
        }
    }

    private static long saturatedAdd(long a, long b) {
        long sum = a + b;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }

    // ---- nodes, held values and matches ----

    /** An object or array whose children the evaluator goes through, by reading or in a tree. */
    private static final class Frame {

        final @Nullable Frame parent;
        final Located node;
        final Item[] items;
        final boolean array;

        /** The elements started so far; in a tree, the number of elements. */
        long length;

        // While reading:
        @Nullable
        String memberName;
        /** Decisions about elements, in the order of the elements. */
        @Nullable
        ArrayDeque<Decision> undecided;

        // In a tree:
        final boolean tree;
        /** The members still to visit. */
        @Nullable
        Iterator<Map.Entry<String, @Nullable Object>> members;
        /** The next element to visit. */
        int nextElement;

        Frame(@Nullable Frame parent, Located node, Item[] items, boolean array, boolean tree) {
            this.parent = parent;
            this.node = node;
            this.items = items;
            this.array = array;
            this.tree = tree;
        }
    }

    /** A value the evaluator holds as a tree, until every match in it has been reported or dropped. */
    private static final class HeldValue {
        long nodes;
        int matches;
    }

    /** A selected node. */
    private static final class Match {

        /** The node; without its value while the reader is at its first event. */
        Located node;

        final Item[] routes;
        final @Nullable HeldValue in;

        /** The routes before this one are decided, and {@code count} is the sum of those that hold. */
        int decidedRoutes;

        long count;

        Match(Located node, Item[] routes, @Nullable HeldValue in) {
            this.node = node;
            this.routes = routes;
            this.in = in;
        }

        /** Whether it is known how often the node is selected; {@link #count} is that number then. */
        boolean decided() {
            while (decidedRoutes < routes.length) {
                Item route = routes[decidedRoutes];
                State state = Condition.state(route.condition);
                if (state == State.PENDING) {
                    return false;
                }
                if (state == State.TRUE) {
                    count = saturatedAdd(count, route.count);
                }
                decidedRoutes++;
            }
            return true;
        }
    }

    /** The match that was reported while the reader is at its first event. */
    private static final class Open {

        final Match match;
        final @Nullable Frame parent;
        final @Nullable String name;
        final int index;
        final Item[] items;
        final Event event;

        Open(Match match, @Nullable Frame parent, @Nullable String name, int index, Item[] items, Event event) {
            this.match = match;
            this.parent = parent;
            this.name = name;
            this.index = index;
            this.items = items;
            this.event = event;
        }
    }

    // ---- the evaluator ----

    private final JsonEvents<@Nullable Object> events;
    private final JsonModel<@Nullable Object> model;
    private final List<Segment> segments;
    /** For each segment, the number of the selectors before it. */
    private final int[] firstSelector;
    /** For each segment, whether it has a filter. */
    private final boolean[] filters;

    /** For each segment, whether it looks at all children of a node: a descendant segment, a wildcard or a filter. */
    private final boolean[] allChildren;

    private final int maxDepth;
    private final int maxResultSize;
    private final long maxBufferedNodes;
    /** Tests filters and counts all visits. */
    private final Evaluator evaluator;

    /** What the selectors of the query decided about the current child, by the number of the selector. */
    private final @Nullable Decision[] decisions;

    private final Items scratch = new Items();
    private final ArrayDeque<Match> queue = new ArrayDeque<>();

    /** The innermost object or array being read. */
    private @Nullable Frame top;

    private @Nullable Match current;
    private @Nullable Open open;
    /** How often the current match is still to be reported, this time included. */
    private long repeats;

    private boolean started;
    private long bufferedNodes;
    private int results;

    /**
     * @param query a query that does not need the {@linkplain Buffering#WHOLE_DOCUMENT whole document}
     */
    @SuppressWarnings("unchecked")
    public StreamingEvaluator(Query query, JsonEvents<?> events, EvaluationLimits limits, long maxBufferedNodes) {
        this.events = (JsonEvents<@Nullable Object>) events;
        this.model = this.events.model();
        this.segments = query.segments();
        this.maxDepth = limits.maxDepth();
        this.maxResultSize = limits.maxResultSize();
        this.maxBufferedNodes = maxBufferedNodes;
        this.evaluator = new Evaluator(null, model, limits);
        this.firstSelector = new int[segments.size()];
        this.filters = new boolean[segments.size()];
        this.allChildren = new boolean[segments.size()];
        int selectors = 0;
        for (int i = 0; i < segments.size(); i++) {
            firstSelector[i] = selectors;
            selectors += segments.get(i).selectors().size();
            filters[i] = segments.get(i).selectors().stream().anyMatch(Filter.class::isInstance);
            allChildren[i] = filters[i]
                    || segments.get(i).descendant()
                    || segments.get(i).selectors().stream().anyMatch(Wildcard.class::isInstance);
        }
        this.decisions = new Decision[selectors];
    }

    /** Moves to the next match; returns false if there is none. */
    public boolean next() {
        if (current != null && repeats > 1) {
            repeats--;
            return report();
        }
        current = null;
        if (open != null) {
            Open match = open;
            open = null;
            enter(match.match.node, match.items, match.event);
        }
        while (true) {
            Match ready = firstOfQueue();
            if (ready != null) {
                current = ready;
                repeats = ready.count;
                return report();
            }
            if (started && top == null) {
                return false;
            }
            if (step()) {
                return report();
            }
        }
    }

    private boolean report() {
        if (results >= maxResultSize) {
            throw Evaluator.tooManyResults(maxResultSize);
        }
        results++;
        return true;
    }

    /** The current match, or null if there is none. */
    public @Nullable Located location() {
        return current == null ? null : current.node;
    }

    /** The value of the current match. */
    public @Nullable Object value() {
        Match match = Objects.requireNonNull(current);
        if (open != null) {
            // Not read yet: read it now, and take the matches inside it from the tree.
            Open at = open;
            open = null;
            match.node = locate(at.parent, at.name, at.index, read(null));
            walk(match.node, at.items, null, false);
        }
        return match.node.value();
    }

    /** The number of nodes held now, for tests. */
    public long bufferedNodes() {
        return bufferedNodes;
    }

    /** Takes the first match of the queue if it is decided; drops matches that turned out not to be selected. */
    private @Nullable Match firstOfQueue() {
        for (Match first = queue.peek(); first != null; first = queue.peek()) {
            if (!first.decided()) {
                return null;
            }
            queue.remove();
            if (first.in != null && --first.in.matches == 0) {
                bufferedNodes -= first.in.nodes;
            }
            if (first.count > 0) {
                return first;
            }
        }
        return null;
    }

    // ---- reading ----

    private Event nextEvent() {
        try {
            return events.next();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reads the value whose first event was read last, as a tree that {@code held} accounts for, if given. */
    private @Nullable Object read(@Nullable HeldValue held) {
        NodeCounter counter = held == null
                ? () -> {}
                : () -> {
                    if (bufferedNodes >= maxBufferedNodes) {
                        throw new JsonPathLimitExceededException(
                                "Query has to hold more than " + maxBufferedNodes + " nodes, the limit");
                    }
                    bufferedNodes++;
                    held.nodes++;
                };
        try {
            return events.readValue(counter);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reads and processes one event; returns true if it was the first event of a match that is reported there. */
    private boolean step() {
        Event event = nextEvent();
        Frame frame = top;
        if (!started) {
            started = true;
            if (event != Event.START_OBJECT && event != Event.START_ARRAY && event != Event.SCALAR) {
                throw new IllegalStateException("The reader is not before a JSON value but read " + event);
            }
            evaluator.visitNodes(1);
            scratch.clear();
            addItem(0, null, 1);
            return begin(null, null, -1, scratch.toArray(Item.NONE), event);
        }
        Objects.requireNonNull(frame);
        switch (event) {
            case MEMBER_NAME -> {
                try {
                    frame.memberName = events.memberName();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return false;
            }
            case END_OBJECT, END_ARRAY -> {
                decide(frame, true);
                top = frame.parent;
                return false;
            }
            default -> {
                return child(frame, event);
            }
        }
    }

    /** Processes the first event of a member or element. */
    private boolean child(Frame parent, Event event) {
        String name = null;
        int index = -1;
        if (parent.array) {
            if (parent.length == Integer.MAX_VALUE) {
                throw new JsonPathLimitExceededException("Array has more than " + Integer.MAX_VALUE + " elements");
            }
            index = (int) parent.length++;
            decide(parent, false);
        } else {
            name = Objects.requireNonNull(parent.memberName);
        }
        evaluator.visitNodes(1);
        if (hasFilter(parent.items)) {
            HeldValue held = new HeldValue();
            Located child = locate(parent, name, index, read(held));
            walk(child, childItems(parent, child, event == Event.SCALAR, name, index), held, true);
            return false;
        }
        Item[] items = childItems(parent, null, event == Event.SCALAR, name, index);
        if (items.length == 0) {
            skip();
            return false;
        }
        return begin(parent, name, index, items, event);
    }

    /** Processes a node that items reach, after its first event: reports it, holds it, or goes on inside it. */
    private boolean begin(@Nullable Frame parent, @Nullable String name, int index, Item[] items, Event event) {
        Located node = locate(parent, name, index, null);
        Item[] routes = routes(items);
        if (routes.length == 0) {
            enter(node, items, event);
            return false;
        }
        Match match = new Match(node, routes, null);
        if (queue.isEmpty() && match.decided()) {
            // Nothing waits before it and nothing decides it later. A route that does not hold has no item.
            current = match;
            repeats = match.count;
            open = new Open(match, parent, name, index, items, event);
            return true;
        }
        HeldValue held = new HeldValue();
        walk(locate(parent, name, index, read(held)), items, held, true);
        return false;
    }

    /** Goes on after the first event of a value: reads what is inside if items can select it, or skips it. */
    private void enter(Located node, Item[] items, Event event) {
        if (event != Event.SCALAR && live(items)) {
            checkDepth(node, items);
            top = new Frame(top, node, items, event == Event.START_ARRAY, false);
        } else {
            skip();
        }
    }

    private void skip() {
        try {
            events.skipValue();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Makes the decisions that the length of an array being read settles; at its end, all of them. */
    private static void decide(Frame array, boolean end) {
        ArrayDeque<Decision> undecided = array.undecided;
        if (undecided == null) {
            return;
        }
        for (Decision first = undecided.peek(); first != null; first = undecided.peek()) {
            if (!end && first.threshold > array.length) {
                return;
            }
            undecided.remove();
            first.decide(array.length);
        }
    }

    // ---- in a tree ----

    /**
     * Queues the matches in a value that is held as a tree, in document order.
     *
     * @param self whether the value itself can be a match, or only what is inside
     */
    private void walk(Located node, Item[] items, @Nullable HeldValue held, boolean self) {
        Frame frame = visit(null, node, items, held, self);
        while (frame != null) {
            Located child;
            String name = null;
            int index = -1;
            try {
                if (frame.members != null) {
                    if (!frame.members.hasNext()) {
                        frame = frame.parent;
                        continue;
                    }
                    Map.Entry<String, @Nullable Object> member = frame.members.next();
                    name = member.getKey();
                    child = frame.node.child(member.getValue(), name);
                } else {
                    if (frame.nextElement == frame.length) {
                        frame = frame.parent;
                        continue;
                    }
                    index = frame.nextElement++;
                    child = frame.node.child(model.element(frame.node.value(), index), index);
                }
            } catch (JsonPathEvaluationException e) {
                throw e;
            } catch (RuntimeException e) {
                throw Evaluator.modelFailure(e, frame.node);
            }
            evaluator.visitNodes(1);
            Item[] childItems = childItems(frame, child, false, name, index);
            if (childItems.length > 0) {
                Frame inside = visit(frame, child, childItems, held, true);
                if (inside != null) {
                    frame = inside;
                }
            }
        }
        if (held != null && held.matches == 0) {
            bufferedNodes -= held.nodes;
        }
    }

    /** Queues a node of a tree if it is a match; returns a frame to go through its children, if items can select them. */
    private @Nullable Frame visit(
            @Nullable Frame parent, Located node, Item[] items, @Nullable HeldValue held, boolean self) {
        if (self) {
            Item[] routes = routes(items);
            if (routes.length > 0) {
                queue.add(new Match(node, routes, held));
                if (held != null) {
                    held.matches++;
                }
            }
        }
        if (!live(items)) {
            return null;
        }
        try {
            Object value = node.value();
            JsonKind kind = model.kind(value);
            if (kind == JsonKind.OBJECT) {
                checkDepth(node, items);
                Frame frame = new Frame(parent, node, items, false, true);
                frame.members = model.members(value).iterator();
                return frame;
            }
            if (kind == JsonKind.ARRAY) {
                checkDepth(node, items);
                Frame frame = new Frame(parent, node, items, true, true);
                frame.length = model.size(value);
                return frame;
            }
            return null;
        } catch (JsonPathEvaluationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw Evaluator.modelFailure(e, node);
        }
    }

    // ---- the rules, the same for both walks ----

    private static Located locate(@Nullable Frame parent, @Nullable String name, int index, @Nullable Object value) {
        if (parent == null) {
            return Located.root(value);
        }
        return name != null ? parent.node.child(value, name) : parent.node.child(value, index);
    }

    /**
     * Fails for an object or array at the depth limit if the query goes through its children, like {@link Evaluator}: a
     * name, index or slice cannot go deeper than the query is long.
     */
    private void checkDepth(Located node, Item[] items) {
        if (node.depth() < maxDepth) {
            return;
        }
        for (Item item : items) {
            if (item.index < segments.size() && allChildren[item.index]) {
                throw Evaluator.tooDeep(maxDepth);
            }
        }
    }

    /** Whether items of a node can select something inside it. */
    private boolean live(Item[] items) {
        for (Item item : items) {
            if (item.index < segments.size()) {
                return true;
            }
        }
        return false;
    }

    /** Whether a filter tests the children of a node with these items. */
    private boolean hasFilter(Item[] items) {
        for (Item item : items) {
            if (item.index < segments.size() && filters[item.index] && Condition.state(item.condition) != State.FALSE) {
                return true;
            }
        }
        return false;
    }

    /** The items that make their node a match. */
    private Item[] routes(Item[] items) {
        int count = 0;
        for (Item item : items) {
            if (item.index == segments.size()) {
                count++;
            }
        }
        if (count == 0) {
            return Item.NONE;
        }
        if (count == items.length) {
            return items;
        }
        return Arrays.stream(items)
                .filter(item -> item.index == segments.size())
                .toArray(Item[]::new);
    }

    /**
     * Computes the items of a child from those of its parent: passes descendant items on and applies the selectors. Each
     * item of the parent counts as a visit, because nested undecided indices can give a node many of them.
     *
     * @param child the child with its value, or null if the value is not known; then no filter may apply
     * @param scalar whether the child is known to be a scalar: only items that have passed all segments matter then
     */
    private Item[] childItems(Frame parent, @Nullable Located child, boolean scalar, @Nullable String name, int index) {
        evaluator.visitNodes(parent.items.length);
        scratch.clear();
        Arrays.fill(decisions, null);
        for (Item item : parent.items) {
            if (item.index == segments.size() || Condition.state(item.condition) == State.FALSE) {
                continue;
            }
            if (item.descendant && !scalar) {
                scratch.add(item);
            }
            if (scalar && item.index + 1 < segments.size()) {
                continue;
            }
            List<Selector> selectors = segments.get(item.index).selectors();
            for (int i = 0; i < selectors.size(); i++) {
                Decision decision =
                        decision(firstSelector[item.index] + i, selectors.get(i), parent, child, name, index);
                if (decision.state != State.FALSE) {
                    evaluator.visitNodes(item.count);
                    addItem(
                            item.index + 1,
                            decision.state == State.TRUE ? item.condition : new Condition(decision, item.condition),
                            item.count);
                }
            }
        }
        return scratch.toArray(parent.items);
    }

    /** Adds the item for a node that has passed the segments before {@code index}. */
    private void addItem(int index, @Nullable Condition condition, long count) {
        boolean descendant = index < segments.size() && segments.get(index).descendant();
        scratch.add(new Item(index, descendant, condition, count));
    }

    /** Whether a selector selects a child; asked and answered once per child, however many items ask. */
    private Decision decision(
            int number, Selector selector, Frame parent, @Nullable Located child, @Nullable String name, int index) {
        Decision decision = decisions[number];
        if (decision == null) {
            decision = decide(selector, parent, child, name, index);
            decisions[number] = decision;
        }
        return decision;
    }

    private Decision decide(
            Selector selector, Frame parent, @Nullable Located child, @Nullable String name, int index) {
        if (selector instanceof Name nameSelector) {
            return Decision.of(nameSelector.name().equals(name));
        }
        if (selector instanceof Wildcard) {
            return Decision.YES;
        }
        if (selector instanceof Filter filter) {
            return Decision.of(evaluator.matches(filter.expr(), Objects.requireNonNull(child)));
        }
        if (!parent.array) {
            return Decision.NO;
        }
        if (parent.tree) {
            return Decision.of(selects(selector, index, parent.length));
        }
        if (decidedAtOnce(selector)) {
            return Decision.of(selects(selector, index, parent.length));
        }
        Decision decision = new Decision(selector, index);
        if (decision.threshold <= parent.length) {
            decision.decide(parent.length);
        } else {
            if (parent.undecided == null) {
                parent.undecided = new ArrayDeque<>();
            }
            parent.undecided.add(decision);
        }
        return decision;
    }
}
