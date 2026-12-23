package org.occflink.viola;

import org.occflink.api.PreparedModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * VIOLA preprocessing artifact: the DFG and the E-GSM model that
 * build-egsm.py compiles from it, ready to be instantiated by
 * {@link EgsmEngine} once per case.
 *
 *  - discover-dfg.py: duplicate (case, activity) rows are dropped before
 *    discovery (keep='first'); DFG edges in first-occurrence order (as
 *    pm4py's Counter), start and end activities likewise.
 *  - build-egsm.py, ported line by line: pres / succs from the DFG edges,
 *    start (end) activities without predecessors (successors) get empty
 *    lists; a root stage "process" with one data-flow guard per activity and
 *    a milestone per end activity; per activity a stage with data-flow guard,
 *    milestone (no successors: its run's milestone; otherwise run milestone
 *    and any other successor active; only itself: never), process-flow guard
 *    ((start activity and no stage active) or any predecessor active), and a
 *    "&lt;a&gt;_run" sub-stage closed on the SensorData_l event.
 *  - Sensor rules: upstream derives rules[a] from a decision tree over sensor
 *    features; benchmark streams carry activity labels, so each activity a
 *    gets a boolean "sensor" f_&lt;a&gt; and rules[a] =
 *    GSM.isInfoModel("SensorData", "f_&lt;a&gt;", 0.5, "&gt;"). An activity event
 *    is one 2-minute window in which only that sensor fired.
 */
public class ViolaPreparedModel implements PreparedModel {

    public static final String INFO = "SensorData";

    /** Activities in upstream's `pres` insertion order (stage order). */
    public final List<String> activities;
    public final Map<String, List<String>> pres;
    public final Map<String, List<String>> succs;
    public final Set<String> startActivities;
    public final Set<String> endActivities;
    final EgsmEngine.ModelDef model;

    public ViolaPreparedModel(ViolaModelSpec spec) {
        Map<List<String>, Integer> dfg = new LinkedHashMap<>();
        Set<String> starts = new LinkedHashSet<>();
        Set<String> ends = new LinkedHashSet<>();
        ViolaNames.requireDistinct(spec.trainingLog);
        for (List<String> raw : spec.trainingLog) {
            List<String> trace = new ArrayList<>();
            for (String a : new LinkedHashSet<>(raw)) trace.add(ViolaNames.id(a));
            if (trace.isEmpty()) continue;
            starts.add(trace.get(0));
            ends.add(trace.get(trace.size() - 1));
            for (int i = 0; i + 1 < trace.size(); i++) {
                dfg.merge(Arrays.asList(trace.get(i), trace.get(i + 1)), 1, Integer::sum);
            }
        }

        Map<String, List<String>> p = new LinkedHashMap<>();
        Map<String, List<String>> s = new LinkedHashMap<>();
        for (List<String> edge : dfg.keySet()) {
            p.computeIfAbsent(edge.get(1), k -> new ArrayList<>()).add(edge.get(0));
            s.computeIfAbsent(edge.get(0), k -> new ArrayList<>()).add(edge.get(1));
        }
        for (String sa : starts) p.putIfAbsent(sa, new ArrayList<>());
        for (String ea : ends) s.putIfAbsent(ea, new ArrayList<>());

        this.pres = p;
        this.succs = s;
        this.activities = new ArrayList<>(p.keySet());
        this.startActivities = starts;
        this.endActivities = ends;
        this.model = buildEgsm(p, s, starts);
    }

    static String rule(String activity) {
        return "GSM.isInfoModel(\"" + INFO + "\", \"f_" + activity + "\", 0.5, \">\")";
    }

    /** build-egsm.py (model part), same element order as the generated siena.xml. */
    private static EgsmEngine.ModelDef buildEgsm(Map<String, List<String>> pres, Map<String, List<String>> succs,
                                                 Set<String> startActivities) {
        EgsmEngine.ModelDef m = new EgsmEngine.ModelDef(INFO);
        m.events.add(INFO + "_e");
        m.events.add(INFO + "_l");
        m.infoAttributes.add("status");
        for (String a : pres.keySet()) m.infoAttributes.add("f_" + a);

        EgsmEngine.StageDef proc = new EgsmEngine.StageDef("process");
        m.stages.add(proc);
        List<String> presKeys = new ArrayList<>(pres.keySet());
        String last = presKeys.get(presKeys.size() - 1);
        for (String activity : presKeys) {
            String r = rule(activity);
            proc.dataGuards.add(new EgsmEngine.GuardDef("process_" + activity + "_dfg",
                    "(" + r + ") and GSM.isEventOccurring(" + INFO + "_e)"));
            EgsmEngine.StageDef val = new EgsmEngine.StageDef(activity);
            proc.subStages.add(val);
            val.dataGuards.add(new EgsmEngine.GuardDef(activity + "_dfg",
                    "(" + r + ") and GSM.isEventOccurring(" + INFO + "_e)"));
            List<String> sc = succs.get(activity);
            if (sc == null) throw new IllegalStateException("KeyError: succs[" + activity + "] (as build-egsm.py)");
            if (sc.isEmpty()) {
                val.milestones.add(new EgsmEngine.GuardDef(activity + "_m",
                        "GSM.isMilestoneAchieved(" + activity + "_run_m)"));
                proc.milestones.add(new EgsmEngine.GuardDef("process_" + activity + "_m",
                        "GSM.isMilestoneAchieved(" + activity + "_m)"));
            } else if (sc.size() == 1 && sc.get(0).equals(activity)) {
                // upstream references an undefined/stale `succ` here; never reached after de-duplication
                val.milestones.add(new EgsmEngine.GuardDef(activity + "_m_" + activity, "false"));
            } else {
                StringBuilder vmc = new StringBuilder();
                for (String succ : sc) {
                    if (!succ.equals(activity)) {
                        vmc.append("GSM.isStageActive(").append(succ).append(")");
                        if (!succ.equals(sc.get(sc.size() - 1))) vmc.append(" or ");
                    }
                }
                val.milestones.add(new EgsmEngine.GuardDef(activity + "_m",
                        "GSM.isMilestoneAchieved(" + activity + "_run_m) and (" + vmc + ")"));
            }
            String firstactexp = "(";
            for (String sa : startActivities) {
                if (sa.equals(activity)) {
                    StringBuilder f = new StringBuilder(firstactexp).append("not (");
                    for (String a2 : presKeys) {
                        f.append("GSM.isStageActive(").append(a2).append(")");
                        f.append(a2.equals(last) ? ")" : " or ");
                    }
                    firstactexp = f.toString();
                }
            }
            StringBuilder predexp = new StringBuilder("(");
            List<String> pr = pres.get(activity);
            for (String pre : pr) {
                predexp.append("GSM.isStageActive(").append(pre).append(")");
                if (!pre.equals(pr.get(pr.size() - 1))) predexp.append(" or ");
            }
            String vpfgexpr;
            if (!firstactexp.equals("(")) {
                vpfgexpr = !predexp.toString().equals("(") ? firstactexp + ") or " + predexp + ")" : firstactexp + ")";
            } else {
                vpfgexpr = predexp + ")";
            }
            val.processGuards.add(new EgsmEngine.GuardDef(activity + "_pfg", vpfgexpr));
            EgsmEngine.StageDef run = new EgsmEngine.StageDef(activity + "_run");
            val.subStages.add(run);
            run.dataGuards.add(new EgsmEngine.GuardDef(activity + "_run_dfg",
                    "(" + r + ") and GSM.isEventOccurring(" + INFO + "_e)"));
            run.milestones.add(new EgsmEngine.GuardDef(activity + "_run_m",
                    "not (" + r + ") and GSM.isEventOccurring(" + INFO + "_l)"));
        }
        return m;
    }

    @Override
    public String algorithmName() {
        return "VIOLA";
    }

    @Override
    public long estimatedSizeBytes() {
        long edges = 0;
        for (List<String> l : pres.values()) edges += l.size();
        return 64L * activities.size() + 16L * edges * 2;
    }
}
