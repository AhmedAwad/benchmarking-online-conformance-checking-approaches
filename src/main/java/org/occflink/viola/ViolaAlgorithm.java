package org.occflink.viola;

import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * VIOLA (Di Federico, Burattin et al.; code github.com/gemmadifederico/VIOLA)
 * on the OCC-Flink SPI: per case, a fresh instance of the E-GSM engine port
 * ({@link EgsmEngine}) running the model build-egsm.py compiles from the DFG
 * (Server.py resets and restarts the engine per case). Each activity event
 * is one sensor window: updateInfoModel with every known sensor 0 and
 * f_&lt;activity&gt; = 1 (unchanged values emit nothing, as upstream).
 *
 * Scoring = validator.py, event by event: the event's label is the
 * activity; an activity is counted once per label when its "&lt;a&gt;_run" stage
 * opens, with the compliance last notified for stage a (onTime vs anything
 * else). cost = out-of-order activities so far; score = onTime / counted
 * (NaN before the first counted activity); detail = the stage-open
 * notifications of this event. Verified event-by-event against the original
 * engine (tools/equivalence/viola).
 *
 * Out of pilot scope: sensor-to-activity recognition (decision-tree rules
 * over real sensor features) and validator.py's false-positive/negative
 * recognition metrics.
 */
public class ViolaAlgorithm implements StreamingConformanceAlgorithm {

    private final ViolaModelSpec spec;
    private transient ViolaPreparedModel model;
    private transient Map<String, CaseState> cases;

    static final class CaseState {
        EgsmEngine engine;
        int events;
        String label = "";
        String activity = "";
        final Map<String, String> actConf = new HashMap<>();
        int onTime;
        int outOfOrder;
    }

    public ViolaAlgorithm(ViolaModelSpec spec, ViolaPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        cases = new LinkedHashMap<>();
    }

    private Object readResolve() {
        this.model = new ViolaPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "VIOLA";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (cases == null) {
            this.model = new ViolaPreparedModel(spec);
            init();
        }
        CaseState cs = cases.get(event.caseId);
        if (cs == null) {
            if (cases.size() >= spec.maxCases) {
                String oldest = cases.keySet().iterator().next();
                cases.remove(oldest);
            }
            cs = new CaseState();
            cs.engine = new EgsmEngine(model.model);
            cases.put(event.caseId, cs);
        }
        cs.events++;

        String a = event.activity.replace(' ', '_');
        String feature = "f_" + a;
        cs.engine.declareAttribute(feature);
        Map<String, Object> message = new LinkedHashMap<>();
        for (String attr : cs.engine.attributeNames()) {
            if (!attr.equals("status")) message.put(attr, 0);
        }
        message.put(feature, 1);
        List<String[]> notes = cs.engine.updateInfoModel(message);

        // validator.py: event row (Label = activity), then the notification rows
        if (!a.equals(cs.label) && !a.isEmpty()) {
            cs.label = a;
            cs.activity = "";
        }
        StringBuilder detail = new StringBuilder();
        for (String[] n : notes) {
            String rec = n[0];
            boolean isRun = rec.endsWith("run");
            if (!rec.equals(cs.activity + "_run") && isRun) {
                if (rec.length() >= 4 && rec.substring(0, rec.length() - 4).equals(cs.label)) {
                    cs.activity = cs.label;
                    if ("onTime".equals(cs.actConf.get(cs.activity))) cs.onTime++;
                    else cs.outOfOrder++;
                }
            }
            if (!isRun && !rec.isEmpty() && !rec.equals("Process")) cs.actConf.put(rec, n[1]);
            if (detail.length() > 0) detail.append(' ');
            detail.append(rec).append(':').append(n[1]);
        }

        int judged = cs.onTime + cs.outOfOrder;
        double score = judged == 0 ? Double.NaN : cs.onTime / (double) judged;
        return new ConformanceSignal(event.caseId, cs.events, cs.outOfOrder, detail.toString(),
                false, event.timestamp, score);
    }

    /** Benchmark instrumentation: number of cases retained. */
    public int casesInMemory() {
        return cases == null ? 0 : cases.size();
    }
}
