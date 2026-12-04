package org.occflink.viola;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of the E-GSM engine core (SMARTifact / PASO,
 * bitbucket.org/polimiisgroup/egsmengine, modules/GSMManager.js) that VIOLA
 * runs its compiled models on: STAGE / DATA (data-flow guards, process-flow
 * guards, milestones) / EVENT / INFORMATION instances, the synchronous
 * EventEmitter dispatch (depth-first, listeners in registration order), the
 * sentry conversion (PARSER.convertExpressionToSentry) and the PAC rules
 * isStageActive / isMilestoneAchieved / isEventOccurring / isInfoModel.
 *
 * Fidelity notes (all reproduced, not fixed):
 *  - setDependencies' duplicate check compares against the wrong array and
 *    never matches, so a guard referencing the same element twice is
 *    registered twice;
 *  - changeState assigns the new state before reset(false), so on
 *    re-opening a closed stage its milestones are re-evaluated, not
 *    invalidated;
 *  - GSM.eval returns false on any exception (unknown element, syntax error);
 *  - attribute change detection uses JavaScript loose equality
 *    ('' == 0), and SensorData_l / SensorData_e fire only if some attribute
 *    value changed.
 * Fault loggers, the UI/snapshot/DDS parts and HTTP feedback are not ported
 * (VIOLA's models have no fault loggers; stage-open notifications are
 * returned to the caller instead of being sent to Server.py).
 *
 * One instance = one process instance (Server.py resets the engine per case).
 */
final class EgsmEngine {

    // ------------------------------------------------------------------ model definition

    /** One sentry: id, converted (JavaScript) expression, parsed form, referenced ids. */
    static final class GuardDef implements Serializable {
        final String id;
        final String sentry;
        final Expr expr;
        final List<String> vars;

        GuardDef(String id, String expression) {
            this.id = id;
            List<String> v = new ArrayList<>();
            this.sentry = convertExpressionToSentry(expression, v);
            this.vars = v;
            Expr e;
            try {
                e = new Parser(sentry).parseAll();
            } catch (RuntimeException ex) {
                e = new Expr.Fail();   // JS eval throws SyntaxError -> GSM.eval returns false
            }
            this.expr = e;
        }
    }

    static final class StageDef implements Serializable {
        final String id;
        final List<GuardDef> dataGuards = new ArrayList<>();
        final List<GuardDef> processGuards = new ArrayList<>();
        final List<GuardDef> milestones = new ArrayList<>();
        final List<StageDef> subStages = new ArrayList<>();

        StageDef(String id) {
            this.id = id;
        }
    }

    /** Compiled E-GSM model: events, root stages, information-model attributes. */
    static final class ModelDef implements Serializable {
        final List<String> events = new ArrayList<>();
        final List<StageDef> stages = new ArrayList<>();
        final String infoName;
        final List<String> infoAttributes = new ArrayList<>();

        ModelDef(String infoName) {
            this.infoName = infoName;
        }
    }

    // ------------------------------------------------------------------ runtime instances

    private static final class Data {
        final String name;
        final String stage;
        final GuardDef def;
        final char type;
        boolean value;
        final List<String> deps = new ArrayList<>();

        Data(String name, String stage, GuardDef def, char type) {
            this.name = name;
            this.stage = stage;
            this.def = def;
            this.type = type;
        }
    }

    private static final class Stage {
        final String name;
        final String parent;
        String status = "regular";
        String state = "unopened";
        String compliance = "onTime";
        final List<String> deps = new ArrayList<>();
        final List<String> dataGuards = new ArrayList<>();
        final List<String> processGuards = new ArrayList<>();
        final List<String> milestones = new ArrayList<>();
        final List<String> childs = new ArrayList<>();

        Stage(String name, String parent) {
            this.name = name;
            this.parent = parent;
        }
    }

    private static final class Event {
        boolean value;
        final List<String> deps = new ArrayList<>();
    }

    private final Map<String, Data> data = new LinkedHashMap<>();
    private final Map<String, Stage> stages = new LinkedHashMap<>();
    private final Map<String, Event> events = new LinkedHashMap<>();
    private final String infoName;
    private final Map<String, Object> attributes = new LinkedHashMap<>();
    private final List<String> infoDeps = new ArrayList<>();
    private final List<String[]> notifications = new ArrayList<>();

    /** initModel: parse events, stages (pre-order), dependencies, first evaluation of all sentries. */
    EgsmEngine(ModelDef model) {
        for (String e : model.events) events.put(e, new Event());
        List<GuardDef> parsed = new ArrayList<>();
        for (StageDef s : model.stages) parseStage(s, "", parsed);
        this.infoName = model.infoName;
        for (String a : model.infoAttributes) attributes.put(a, "");
        // setDependencies
        for (GuardDef g : parsed) {
            for (String var : g.vars) {
                if (data.containsKey(var)) data.get(var).deps.add(g.id);
                else if (events.containsKey(var)) events.get(var).deps.add(g.id);
                else if (stages.containsKey(var)) stages.get(var).deps.add(g.id);
                else if (var.equals(infoName)) infoDeps.add(g.id);
            }
        }
        for (Data d : new ArrayList<>(data.values())) update(d, false);
    }

    private void parseStage(StageDef def, String parent, List<GuardDef> parsed) {
        Stage st = new Stage(def.id, parent);
        stages.put(def.id, st);
        for (GuardDef g : def.dataGuards) {
            data.put(g.id, new Data(g.id, def.id, g, 'D'));
            st.dataGuards.add(g.id);
            parsed.add(g);
        }
        for (GuardDef g : def.processGuards) {
            data.put(g.id, new Data(g.id, def.id, g, 'P'));
            st.processGuards.add(g.id);
            parsed.add(g);
        }
        for (GuardDef g : def.milestones) {
            data.put(g.id, new Data(g.id, def.id, g, 'M'));
            st.milestones.add(g.id);
            parsed.add(g);
        }
        for (StageDef sub : def.subStages) {
            st.childs.add(sub.id);
            parseStage(sub, def.id, parsed);
        }
    }

    // ------------------------------------------------------------------ external input

    /**
     * updateInfoModel2(name, timestamp, message) followed by
     * INFORMATION.changeAttributes; returns the stage-open notifications
     * (stage, compliance) emitted while processing it, in order.
     */
    List<String[]> updateInfoModel(Map<String, Object> message) {
        notifications.clear();
        boolean changedValue = false;
        boolean changedStatus = false;
        String customStatus = null;
        for (Map.Entry<String, Object> e : message.entrySet()) {
            if (!attributes.containsKey(e.getKey())) continue;
            customStatus = (customStatus == null ? "undefined" : customStatus) + "_" + jsString(e.getValue());
            if (!looseEquals(attributes.get(e.getKey()), e.getValue())) {
                changedValue = true;
                attributes.put(e.getKey(), e.getValue());
                if (e.getKey().equals("status")) changedStatus = true;
            }
        }
        if (changedValue && !changedStatus && customStatus != null) {
            attributes.put("status", customStatus);
            changedStatus = true;
        }
        if (changedValue && changedStatus) {
            if (events.containsKey(infoName + "_l") && events.containsKey(infoName + "_e")) {
                emitEvent(infoName + "_l");
                emitEvent(infoName + "_e");
                for (String dep : infoDeps) {
                    Data d = data.get(dep);
                    if (d != null && d.type == 'P') update(d, false);
                }
            }
        }
        return new ArrayList<>(notifications);
    }

    Iterable<String> attributeNames() {
        return attributes.keySet();
    }

    void declareAttribute(String name) {
        attributes.putIfAbsent(name, "");
    }

    // ------------------------------------------------------------------ EventManager dispatch

    private void emit(String name, List<String> deps) {
        if (events.containsKey(name)) {             // EVENTO listener
            for (String k : deps) {
                Data d = data.get(k);
                if (d != null) update(d, false);
            }
        } else if (stages.containsKey(name)) {      // STAGE listener
            for (String k : deps) {
                Data d = data.get(k);
                if (d != null) update(d, false);
            }
            for (String k : deps) {
                Stage s = stages.get(k);
                if (s != null) update(s);
            }
        } else if (data.containsKey(name)) {        // DATA listener
            for (String k : deps) {
                Stage s = stages.get(k);
                if (s != null) update(s);
            }
            for (char t : new char[]{'P', 'F', 'D', 'M'}) {
                for (String k : deps) {
                    Data d = data.get(k);
                    if (d != null && d.type == t) update(d, false);
                }
            }
        }
    }

    private void emitEvent(String name) {
        Event ev = events.get(name);
        ev.value = true;
        emit(name, ev.deps);
        ev.value = false;
        emit(name, ev.deps);
    }

    // ------------------------------------------------------------------ DATA

    private void update(Data d, boolean invalidator) {
        boolean oldValue = d.value;
        boolean newValue = d.value;
        if (d.type == 'D' || d.type == 'P') {
            newValue = eval(d.def.expr);
        } else if (d.type == 'M') {
            if ("opened".equals(stages.get(d.stage).state)) newValue = eval(d.def.expr);
            else if (invalidator) newValue = false;
        }
        if (oldValue != newValue) {
            d.value = newValue;
            if (d.type != 'P') {
                List<String> dep = new ArrayList<>();
                dep.add(d.stage);
                dep.addAll(d.deps);
                emit(d.name, dep);
            }
        }
    }

    // ------------------------------------------------------------------ STAGE

    private void reset(Stage s, boolean resetStage) {
        if (resetStage) {
            changeState(s, "unopened");
            s.status = "regular";
            s.compliance = "onTime";
        }
        for (String ch : s.childs) reset(stages.get(ch), true);
        for (Data d : new ArrayList<>(data.values())) {
            if (d.stage.equals(s.name) && d.type == 'M') update(d, true);
        }
        for (Data d : new ArrayList<>(data.values())) {
            if (d.stage.equals(s.name) && d.type == 'P') update(d, true);
        }
    }

    private void changeState(Stage s, String newState) {
        String oldState = s.state;
        s.state = newState;
        if (oldState.equals("closed") && (newState.equals("opened") || newState.equals("unopened"))) {
            reset(s, false);
        }
    }

    private boolean parentAllowsOpen(Stage s) {
        Stage p = stages.get(s.parent);
        return p == null || p.state.equals("opened");
    }

    private boolean anyValue(List<String> ids) {
        boolean r = false;
        for (String id : ids) r = r || data.get(id).value;
        return r;
    }

    private boolean checkOnTimeOutOfOrder(Stage s) {
        boolean checkProcess = s.processGuards.isEmpty();
        for (String id : s.processGuards) checkProcess = checkProcess || data.get(id).value;
        return !checkProcess;
    }

    private boolean checkOpenedToClosed(Stage s) {
        Stage p = stages.get(s.parent);
        boolean checkParent = p != null && p.state.equals("closed");
        return anyValue(s.milestones) || checkParent;
    }

    private void setUnopenedOnTimeRegularToSkipped(Stage s) {
        for (Stage other : new ArrayList<>(stages.values())) {
            if (!other.name.equals(s.name) && other.state.equals("unopened")
                    && other.compliance.equals("onTime") && other.status.equals("regular")) {
                for (String p : s.processGuards) {
                    String sentry = data.get(p).def.sentry;
                    if (sentry.contains("GSM.isStageActive(\"" + other.name + "\")")) {
                        other.compliance = "skipped";
                    } else {
                        for (String m : other.milestones) {
                            if (m != null && sentry.contains(m)) other.compliance = "skipped";
                        }
                    }
                }
            }
        }
    }

    private void update(Stage s) {
        if (s.state.equals("unopened")) {
            if (anyValue(s.dataGuards) && parentAllowsOpen(s)) {
                changeState(s, "opened");
                if (s.compliance.equals("onTime") && checkOnTimeOutOfOrder(s)) {
                    s.compliance = "outOfOrder";
                    setUnopenedOnTimeRegularToSkipped(s);
                } else if (s.compliance.equals("skipped")) {
                    s.compliance = "outOfOrder";
                    setUnopenedOnTimeRegularToSkipped(s);
                }
                notifications.add(new String[]{s.name, s.compliance});
            }
        } else if (s.state.equals("opened")) {
            if (checkOpenedToClosed(s)) changeState(s, "closed");
        } else if (s.state.equals("closed")) {
            if (anyValue(s.dataGuards) && parentAllowsOpen(s)) {
                boolean outOfOrder = checkOnTimeOutOfOrder(s);
                changeState(s, "opened");
                if (s.compliance.equals("onTime") && outOfOrder) {
                    s.compliance = "outOfOrder";
                    setUnopenedOnTimeRegularToSkipped(s);
                }
                notifications.add(new String[]{s.name, s.compliance});
            }
        }
        List<String> dep = new ArrayList<>();
        if (s.state.equals("closed") && !s.childs.isEmpty()) dep.addAll(s.childs);
        dep.addAll(s.deps);
        emit(s.name, dep);
    }

    // ------------------------------------------------------------------ PAC rules / evaluation

    private boolean eval(Expr e) {
        try {
            return e.eval(this);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    boolean isStageActive(String id) {
        Stage s = stages.get(id);
        if (s == null) throw new IllegalStateException("unknown stage " + id);
        return s.state.equals("opened");
    }

    boolean isMilestoneAchieved(String id) {
        Data d = data.get(id);
        if (d == null) throw new IllegalStateException("unknown milestone " + id);
        return d.value;
    }

    boolean isEventOccurring(String id) {
        Event e = events.get(id);
        if (e == null) throw new IllegalStateException("unknown event " + id);
        return e.value;
    }

    boolean isInfoModel(String model, String attribute, double value, String op) {
        if (!model.equals(infoName)) throw new IllegalStateException("unknown info model " + model);
        if (!attributes.containsKey(attribute)) return false;
        double v = jsNumber(attributes.get(attribute));
        switch (op) {
            case "==": return v == value;
            case "!=": return v != value;
            case "<=": return v <= value;
            case ">=": return v >= value;
            case "<": return v < value;
            case ">": return v > value;
            default: return false;
        }
    }

    private static double jsNumber(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        String s = String.valueOf(o).trim();
        if (s.isEmpty()) return 0;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static String jsString(Object o) {
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            if (d == Math.rint(d) && !Double.isInfinite(d)) return Long.toString((long) d);
            return Double.toString(d);
        }
        return String.valueOf(o);
    }

    /** JavaScript loose equality for the string/number values the information model holds. */
    private static boolean looseEquals(Object a, Object b) {
        if (a instanceof String && b instanceof String) return a.equals(b);
        return jsNumber(a) == jsNumber(b);
    }

    // ------------------------------------------------------------------ PARSER.convertExpressionToSentry

    private static final Pattern ARG = Pattern.compile("\\((\\w+)\\)");

    static String convertExpressionToSentry(String expr, List<String> vars) {
        Matcher m = ARG.matcher(expr);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            vars.add(m.group(1));
            m.appendReplacement(sb, "(\"" + m.group(1) + "\")");
        }
        m.appendTail(sb);
        String sentry = sb.toString();
        sentry = sentry.replace(" and ", " && ");
        sentry = sentry.replace(" or ", " || ");
        Pattern not = Pattern.compile("((not )|( not))");
        Matcher n;
        while ((n = not.matcher(sentry)).find()) {
            sentry = sentry.substring(0, n.start()) + "!" + sentry.substring(n.end());
        }
        return sentry;
    }

    // ------------------------------------------------------------------ expressions

    interface Expr extends Serializable {
        boolean eval(EgsmEngine g);

        final class Fail implements Expr {
            public boolean eval(EgsmEngine g) {
                throw new IllegalStateException("unparseable sentry");
            }
        }

        final class Const implements Expr {
            final boolean v;
            Const(boolean v) { this.v = v; }
            public boolean eval(EgsmEngine g) { return v; }
        }

        final class Not implements Expr {
            final Expr e;
            Not(Expr e) { this.e = e; }
            public boolean eval(EgsmEngine g) { return !e.eval(g); }
        }

        final class And implements Expr {
            final Expr l, r;
            And(Expr l, Expr r) { this.l = l; this.r = r; }
            public boolean eval(EgsmEngine g) { return l.eval(g) && r.eval(g); }
        }

        final class Or implements Expr {
            final Expr l, r;
            Or(Expr l, Expr r) { this.l = l; this.r = r; }
            public boolean eval(EgsmEngine g) { return l.eval(g) || r.eval(g); }
        }

        final class Call implements Expr {
            final String fn;
            final List<Object> args;
            Call(String fn, List<Object> args) { this.fn = fn; this.args = args; }
            public boolean eval(EgsmEngine g) {
                switch (fn) {
                    case "isStageActive": return g.isStageActive((String) args.get(0));
                    case "isMilestoneAchieved": return g.isMilestoneAchieved((String) args.get(0));
                    case "isEventOccurring": return g.isEventOccurring((String) args.get(0));
                    case "isInfoModel":
                        return g.isInfoModel((String) args.get(0), (String) args.get(1),
                                jsNumber(args.get(2)), (String) args.get(3));
                    default: throw new IllegalStateException("GSM." + fn + " is not a function");
                }
            }
        }
    }

    /** Recursive-descent parser for the converted sentries (JavaScript precedence: ! > && > ||). */
    private static final class Parser {
        private final String s;
        private int i;

        Parser(String s) {
            this.s = s;
        }

        Expr parseAll() {
            Expr e = or();
            ws();
            if (i != s.length()) throw new IllegalArgumentException("trailing input at " + i + ": " + s);
            return e;
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private boolean eat(String tok) {
            ws();
            if (s.startsWith(tok, i)) {
                i += tok.length();
                return true;
            }
            return false;
        }

        private Expr or() {
            Expr e = and();
            while (eat("||")) e = new Expr.Or(e, and());
            return e;
        }

        private Expr and() {
            Expr e = unary();
            while (eat("&&")) e = new Expr.And(e, unary());
            return e;
        }

        private Expr unary() {
            if (eat("!")) return new Expr.Not(unary());
            return primary();
        }

        private Expr primary() {
            if (eat("(")) {
                Expr e = or();
                if (!eat(")")) throw new IllegalArgumentException("missing ) in " + s);
                return e;
            }
            if (eat("true")) return new Expr.Const(true);
            if (eat("false")) return new Expr.Const(false);
            if (eat("GSM.")) {
                int st = i;
                while (i < s.length() && Character.isJavaIdentifierPart(s.charAt(i))) i++;
                String fn = s.substring(st, i);
                if (!eat("(")) throw new IllegalArgumentException("call without ( in " + s);
                List<Object> args = new ArrayList<>();
                if (!eat(")")) {
                    do {
                        args.add(literal());
                    } while (eat(","));
                    if (!eat(")")) throw new IllegalArgumentException("missing ) after args in " + s);
                }
                return new Expr.Call(fn, Collections.unmodifiableList(args));
            }
            throw new IllegalArgumentException("unexpected input at " + i + ": " + s);
        }

        private Object literal() {
            ws();
            if (i < s.length() && s.charAt(i) == '"') {
                int end = s.indexOf('"', i + 1);
                String v = s.substring(i + 1, end);
                i = end + 1;
                return v;
            }
            int st = i;
            while (i < s.length() && "0123456789.-+eE".indexOf(s.charAt(i)) >= 0) i++;
            if (st == i) throw new IllegalArgumentException("bad literal at " + i + ": " + s);
            return Double.parseDouble(s.substring(st, i));
        }
    }
}
