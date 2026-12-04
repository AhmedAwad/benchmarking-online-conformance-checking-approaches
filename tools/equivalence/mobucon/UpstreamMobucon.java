import org.processmining.ltl2automaton.plugins.automaton.Automaton;
import org.processmining.ltl2automaton.plugins.automaton.State;
import org.processmining.ltl2automaton.plugins.automaton.Transition;
import org.processmining.ltl2automaton.plugins.formula.DefaultParser;
import org.processmining.ltl2automaton.plugins.formula.Formula;
import org.processmining.ltl2automaton.plugins.formula.conjunction.ConjunctionFactory;
import org.processmining.ltl2automaton.plugins.formula.conjunction.ConjunctionTreeLeaf;
import org.processmining.ltl2automaton.plugins.formula.conjunction.ConjunctionTreeNode;
import org.processmining.ltl2automaton.plugins.formula.conjunction.DefaultTreeFactory;
import org.processmining.ltl2automaton.plugins.formula.conjunction.GroupedTreeConjunction;
import org.processmining.ltl2automaton.plugins.formula.conjunction.TreeFactory;
import org.processmining.mobuconltl.DispositionsGenerator;
import org.processmining.plugins.declareminer.ExecutableAutomaton;
import org.processmining.plugins.declareminer.PossibleNodes;
import org.processmining.plugins.declareminer.enumtypes.DeclareTemplate;
import org.processmining.plugins.declareminer.templates.LTLFormula;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for Mobucon LTL (Maggi et al.): the per-event logic of
 * org.processmining.mobuconltl.MoBuConLTL (accept() for the model, simple()
 * per event), transplanted statement by statement because simple() needs
 * an Operational-Support Session; every automaton operation runs on the
 * ORIGINAL classes: LTLFormula.getFormulaByTemplate (DeclareMiner),
 * ltl2automaton (DefaultParser + GroupedTreeConjunction + reduce),
 * ExecutableAutomaton / PossibleNodes, DispositionsGenerator.
 *
 * Reproduced as upstream: the global conjunction automaton gates each event
 * (globally violating events do not advance any automaton and copy the
 * previous per-constraint statuses); with coloured = true (hard-coded
 * upstream) a global violation triggers the conflicting-set diagnosis
 * (subsets of increasing size, then the minimality check), single-constraint
 * sets mark "viol", larger ones "conflict"; the diagnosis REASSIGNS the
 * case's global automaton (upstream stores the last one built). Weights are
 * all 1. Not reproduced: health window and fluent strings (not compared).
 *
 * Activity labels are prefixed with "ev_" before formula substitution:
 * upstream substitutes the template parameters "A","B" by plain string
 * replace, which our synthetic activity names A, B, ... would corrupt.
 * Automata are cached per formula string (Automaton is immutable; every
 * use gets a fresh ExecutableAutomaton).
 *
 * Output: cost = cumulative eventAffection (per-constraint violation events
 * + 1 per globally violating event), score = fraction of constraints not
 * "viol", detail = TEMPLATE(a[,b])=STATUS in declare.txt order.
 *
 * Usage: UpstreamMobucon <equivalence dir> [maxEvents] [scenario]
 * The conflict diagnosis enumerates ordered constraint sequences and builds an
 * automaton for each: hours per few hundred events on 13 constraints, so runs
 * are capped at maxEvents stream events per scenario (lines are flushed as
 * written; compare with compare.py --prefix).
 */
public class UpstreamMobucon {

    static final Map<String, Automaton> CACHE = new HashMap<>();

    static Automaton build(String formula) {
        return CACHE.computeIfAbsent(formula, f -> {
            try {
                List<Formula> parsed = new ArrayList<>();
                parsed.add(new DefaultParser(f).parse());
                TreeFactory<ConjunctionTreeNode, ConjunctionTreeLeaf> tf = DefaultTreeFactory.getInstance();
                ConjunctionFactory<? extends GroupedTreeConjunction> cf = GroupedTreeConjunction.getFactory(tf);
                GroupedTreeConjunction conj = cf.instance(parsed);
                return conj.getAutomaton().op.reduce();
            } catch (Exception e) {
                throw new RuntimeException(f, e);
            }
        });
    }

    static DeclareTemplate template(String t) {
        switch (t) {
            case "INIT": return DeclareTemplate.Init;
            case "EXISTENCE": return DeclareTemplate.Existence;
            case "ABSENCE": return DeclareTemplate.Absence;
            case "EXACTLY1": return DeclareTemplate.Exactly1;
            case "RESPONDED_EXISTENCE": return DeclareTemplate.Responded_Existence;
            case "RESPONSE": return DeclareTemplate.Response;
            case "PRECEDENCE": return DeclareTemplate.Precedence;
            case "SUCCESSION": return DeclareTemplate.Succession;
            case "ALTERNATE_RESPONSE": return DeclareTemplate.Alternate_Response;
            case "ALTERNATE_PRECEDENCE": return DeclareTemplate.Alternate_Precedence;
            case "CHAIN_RESPONSE": return DeclareTemplate.Chain_Response;
            case "CHAIN_PRECEDENCE": return DeclareTemplate.Chain_Precedence;
            case "CO_EXISTENCE": return DeclareTemplate.CoExistence;
            default: throw new IllegalArgumentException(t);
        }
    }

    static String lab(String activity) { return "ev_" + activity; }

    /** upstream: does some outgoing transition of the current state parse the label? */
    static boolean parses(ExecutableAutomaton ea, String label) {
        PossibleNodes current = ea.currentState();
        if (current != null && !(current.get(0) == null)) {
            for (Transition out : current.output()) {
                if (out.parses(label)) return true;
            }
        }
        return false;
    }

    static final class CaseState {
        ExecutableAutomaton execAut;
        ExecutableAutomaton[] pExecAut;
        String[] status;
        int evPos = -1;
        List<String> replay = new ArrayList<>();
        double affection = 0;
    }

    public static void main(String[] args) throws Exception {
        int maxEvents = args.length > 1 ? Integer.parseInt(args[1]) : Integer.MAX_VALUE;
        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            if (args.length > 2 && !dir.getName().equals(args[2])) continue;
            List<String[]> cons = new ArrayList<>();
            for (String l : Files.readAllLines(new File(dir, "declare.txt").toPath(), StandardCharsets.UTF_8)) {
                if (!l.trim().isEmpty() && !l.startsWith("#")) cons.add(l.trim().split("\\s+"));
            }
            // MoBuConLTL.accept(): one formula per constraint, then their conjunction
            String[] forms = new String[cons.size()];
            String formula = "(";
            for (int i = 0; i < cons.size(); i++) {
                String[] c = cons.get(i);
                String currentF = LTLFormula.getFormulaByTemplate(template(c[0]));
                String[] params = {"A", "B"};
                for (int p = 0; p < c.length - 1; p++) {
                    String actualParameter = "(\"" + lab(c[p + 1]) + "\")";
                    currentF = currentF.replace("\"" + params[p] + "\"", actualParameter.replaceAll(" ", "_"));
                }
                currentF = currentF.replace("/\\ event==COMPLETE", "");
                currentF = currentF.replace("/\\ event==complete", "");
                currentF = currentF.replace("activity==", "");
                forms[i] = currentF;
                formula = formula + currentF + (i != forms.length - 1 ? ")&&(" : ")");
            }
            Automaton globalAut = build(formula);
            Automaton[] pAut = new Automaton[forms.length];
            for (int j = 0; j < forms.length; j++) pAut[j] = build(forms[j]);

            Map<String, CaseState> cases = new HashMap<>();
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            long t0 = System.currentTimeMillis();
            try (PrintWriter w = new PrintWriter(new File(dir, "up-Mobucon.tsv"), "UTF-8")) {
                for (int e = 0; e < Math.min(events.size(), maxEvents); e++) {
                    String[] ev = events.get(e).split("\t");
                    CaseState cs = cases.computeIfAbsent(ev[0], k -> {
                        CaseState s = new CaseState();
                        s.execAut = new ExecutableAutomaton(globalAut);
                        s.execAut.ini();
                        s.pExecAut = new ExecutableAutomaton[pAut.length];
                        for (int j = 0; j < pAut.length; j++) {
                            s.pExecAut[j] = new ExecutableAutomaton(pAut[j]);
                            s.pExecAut[j].ini();
                        }
                        s.status = new String[pAut.length];
                        return s;
                    });
                    step(cs, lab(ev[1]), forms);
                    int healthy = 0;
                    StringBuilder det = new StringBuilder();
                    for (int i = 0; i < forms.length; i++) {
                        if (!"viol".equals(cs.status[i])) healthy++;
                        String[] c = cons.get(i);
                        if (det.length() > 0) det.append(" | ");
                        det.append(c[0]).append('(').append(c[1]).append(c.length > 2 ? "," + c[2] : "").append(")=")
                                .append(cs.status[i].toUpperCase().replace('.', '_'));
                    }
                    double score = (double) healthy / forms.length;
                    w.println(e + "\t" + (long) cs.affection + "\t" + score + "\tfalse\t" + det);
                    w.flush();
                }
            }
            System.out.println("upstream Mobucon: " + dir.getName() + " " + events.size() + " events, "
                    + (System.currentTimeMillis() - t0) + " ms, automata cached " + CACHE.size());
        }
    }

    /** MoBuConLTL.simple() for one event of one case (weights = 1, coloured = true). */
    static void step(CaseState cs, String label, String[] forms) {
        double eventAffection = 0;
        cs.evPos++;
        int evPos = cs.evPos;
        String[] prev = cs.status.clone();
        boolean violated = !parses(cs.execAut, label);
        if (!violated) {
            cs.execAut.next(label);
            cs.replay.add(label);
        }
        if (!violated) {
            for (int i = 0; i < cs.pExecAut.length; i++) {
                boolean violatedIth = !parses(cs.pExecAut[i], label);
                if (violatedIth) {
                    eventAffection += 1;
                } else {
                    cs.pExecAut[i].next(label);
                }
                PossibleNodes current = cs.pExecAut[i].currentState();
                if (!violatedIth) {
                    if (current.isAccepting()) {
                        cs.status[i] = "poss.sat";
                        for (State state : current) {
                            if (state.isAccepting()) {
                                for (Transition t : state.getOutput()) {
                                    if (t.isAll() && t.getTarget().equals(state)) cs.status[i] = "sat";
                                }
                            }
                        }
                    } else {
                        cs.status[i] = "poss.viol";
                    }
                } else {
                    cs.status[i] = "viol";
                }
            }
        } else {
            for (int i = 0; i < cs.status.length; i++) {
                cs.status[i] = evPos > 0 ? prev[i] : "poss.sat";
            }
            // coloured diagnosis
            List<String[]> conflictingSets = new ArrayList<>();
            int g = 1;
            while (g <= forms.length && conflictingSets.isEmpty()) {
                String[][] cands = DispositionsGenerator.generateDisp(forms, g);
                for (String[] cand : cands) {
                    StringBuilder f = new StringBuilder("(");
                    for (int k = 0; k < cand.length; k++) f.append(cand[k]).append(k != cand.length - 1 ? ")&&(" : ")");
                    cs.execAut = new ExecutableAutomaton(build(f.toString()));
                    cs.execAut.ini();
                    boolean conflViolated = false;
                    for (int r = 0; r <= cs.replay.size(); r++) {
                        String l = r < cs.replay.size() ? cs.replay.get(r) : label;
                        conflViolated = !parses(cs.execAut, l);
                        if (!conflViolated) cs.execAut.next(l);
                    }
                    if (conflViolated) conflictingSets.add(cand);
                }
                g++;
            }
            List<String[]> finConfl = new ArrayList<>(conflictingSets);
            for (String[] currentConfl : conflictingSets) {
                boolean minimalConfl = true;
                int j = 0;
                if (currentConfl.length > 1) {
                    while (j < currentConfl.length && minimalConfl) {
                        List<String> formVect = new ArrayList<>();
                        for (String x : currentConfl) if (!x.equals(currentConfl[j])) formVect.add(x);
                        StringBuilder f = new StringBuilder("(");
                        for (int k = 0; k < formVect.size(); k++) f.append(formVect.get(k)).append(k != formVect.size() - 1 ? ")&&(" : ")");
                        cs.execAut = new ExecutableAutomaton(build(f.toString()));
                        cs.execAut.ini();
                        for (int r = 0; r <= cs.replay.size(); r++) {
                            String l = r < cs.replay.size() ? cs.replay.get(r) : label;
                            boolean hasNext = r < cs.replay.size() - 1;   // upstream: moevents.hasNext() after taking l
                            boolean conflViolated = !parses(cs.execAut, l);
                            if (conflViolated) {
                                if (!hasNext) minimalConfl = false;
                            } else {
                                cs.execAut.next(l);
                            }
                        }
                        j++;
                    }
                }
                if (!minimalConfl) finConfl.remove(currentConfl);
            }
            for (String[] currentConfl : finConfl) {
                for (String x : currentConfl) {
                    for (int l = 0; l < forms.length; l++) {
                        if (x.equals(forms[l])) {
                            if (currentConfl.length == 1) {
                                cs.status[l] = "viol";
                                eventAffection += 1;
                            } else {
                                cs.status[l] = "conflict";
                            }
                        }
                    }
                }
            }
        }
        if (violated) eventAffection += 1;
        cs.affection += eventAffection;
    }
}
