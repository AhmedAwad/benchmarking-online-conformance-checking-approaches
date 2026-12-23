import org.processmining.contexts.uitopia.UIPluginContext;
import org.processmining.framework.connections.Connection;
import org.processmining.framework.plugin.PluginContext;
import org.processmining.framework.plugin.ProMFuture;
import org.processmining.framework.util.Pair;
import org.processmining.models.graphbased.directed.DirectedGraphElementWeights;
import org.processmining.models.graphbased.directed.petrinet.Petrinet;
import org.processmining.models.graphbased.directed.petrinet.elements.Place;
import org.processmining.models.graphbased.directed.petrinet.elements.Transition;
import org.processmining.models.graphbased.directed.petrinet.impl.PetrinetFactory;
import org.processmining.models.graphbased.directed.transitionsystem.AcceptStateSet;
import org.processmining.models.graphbased.directed.transitionsystem.CoverabilityGraph;
import org.processmining.models.graphbased.directed.transitionsystem.StartStateSet;
import org.processmining.models.graphbased.directed.transitionsystem.State;
import org.processmining.models.graphbased.directed.transitionsystem.TransitionSystem;
import org.processmining.models.semantics.petrinet.Marking;
import org.processmining.models.semantics.petrinet.PetrinetSemantics;
import org.processmining.models.semantics.petrinet.impl.PetrinetSemanticsFactory;
import org.processmining.plugins.petrinet.behavioralanalysis.CGGenerator;
import org.processmining.plugins.transitionsystem.regions.RegionConstructor;
import org.processmining.streamconformance.regions.model.ConformanceTracker;
import org.processmining.streamconformance.regions.plugin.cg.CoverabilityGraphExtenderWithDistance;
import org.processmining.streamconformance.regions.plugin.cg.ExtendedCoverabilityGraph;

import java.io.File;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Upstream side for OCTS (Burattin and Carmona 2017), the approach of the demo
 * paper: the ORIGINAL CoverabilityGraphExtenderWithDistance, ProM's minimal
 * region extractor and the ORIGINAL ConformanceTracker, with the plug-in's
 * default settings (one state per case, cost 100 for both kinds of deviation;
 * written here divided by 100).
 *
 * The original builds its system in the order of hash sets over random ids, so
 * it is run several times; run k goes to up-OCTS_regions_.k.tsv. See
 * tools/equivalence/README.md for how a run is chosen as the fixture.
 *
 * Usage: UpstreamOctsRegions &lt;equivalence dir&gt; &lt;runs&gt;
 */
public class UpstreamOctsRegions {

    private static final ExecutorService POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r);
        t.setDaemon(true);
        return t;
    });
    private static final Map<Class<?>, Object> DONE = new HashMap<>();
    private static TransitionSystem system;

    /** A plug-in context that does nothing but provide threads and the regions of the current system. */
    private static Object stub(Class<?> type) {
        return Proxy.newProxyInstance(UpstreamOctsRegions.class.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
            if (m.getName().equals("getExecutor")) return POOL;
            if (m.getName().equals("hashCode")) return System.identityHashCode(p);
            if (m.getName().equals("equals")) return p == a[0];
            if (m.getName().startsWith("tryToFindOrConstruct"))
                return RegionConstructor.getGeneralizedExcitationRegions((PluginContext) p, system);
            Class<?> r = m.getReturnType();
            if (r == boolean.class) return false;
            if (r == int.class) return 0;
            if (r == ProMFuture.class) return new ProMFuture<Object>(Object.class, "") {
                @Override protected Object doInBackground() { return null; }
            };
            return r.isInterface() ? stub(r) : null;
        });
    }

    static class Context extends UIPluginContext {
        Context() { super(null, null); }
        @Override
        public <T, C extends Connection> T tryToFindOrConstructFirstObject(Class<T> type, Class<C> c, String role, Object... in) {
            try {
                if (!DONE.containsKey(type))
                    DONE.put(type, RegionConstructor.constructMinimalRegions((PluginContext) stub(PluginContext.class), system));
                return type.cast(DONE.get(type));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    private static void set(Object o, String field, Object value) throws Exception {
        Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, value);
    }

    public static void main(String[] args) throws Exception {
        PrintStream out = System.out;
        System.setOut(new PrintStream(new OutputStream() {      // the original prints every added arc
            @Override public void write(int b) { }
            @Override public void write(byte[] b, int off, int len) { }
        }));
        Field theUnsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object context = ((sun.misc.Unsafe) theUnsafe.get(null)).allocateInstance(Context.class);

        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            for (int run = 1; run <= Integer.parseInt(args[1]); run++) {
                DONE.clear();
                Marking init = new Marking();
                Petrinet net = load(new File(dir, "net.txt"), init);
                PetrinetSemantics sem = PetrinetSemanticsFactory.regularPetrinetSemantics(Petrinet.class);
                sem.initialize(net.getTransitions(), init);
                CoverabilityGraph cg = CGGenerator.getCoverabilityGraph(net, init, sem);
                system = cg;
                StartStateSet start = new StartStateSet();
                AcceptStateSet accept = new AcceptStateSet();
                for (Object s : cg.getStates()) {
                    if (cg.getInEdges(cg.getNode(s)).isEmpty()) start.add(s);
                    if (cg.getOutEdges(cg.getNode(s)).isEmpty()) accept.add(s);
                }
                CoverabilityGraphExtenderWithDistance extender = new CoverabilityGraphExtenderWithDistance();
                set(extender, "context", context);
                set(extender, "transitionSystem", cg);
                Method alphabet = extender.getClass().getDeclaredMethod("getProcessAlphabet");
                alphabet.setAccessible(true);
                set(extender, "alphabet", new LinkedList<Object>((Set<?>) alphabet.invoke(extender)));
                Object[] octs = extender.extend(cg, start, accept, 100, 100);

                ConformanceTracker tracker = new ConformanceTracker((ExtendedCoverabilityGraph) octs[0],
                        (DirectedGraphElementWeights) octs[1], start, accept, 1, Integer.MAX_VALUE, 10, 100);
                Map<String, Integer> cost = new HashMap<>();
                try (PrintWriter w = new PrintWriter(new File(dir, "up-OCTS_regions_." + run + ".tsv"), "UTF-8")) {
                    for (int i = 0; i < events.size(); i++) {
                        String[] e = events.get(i).split("\t");
                        Pair<State, Integer> step = tracker.replay(e[0], e[1]);
                        w.println(i + "\t" + cost.merge(e[0], step.getSecond(), Integer::sum) / 100 + "\tNaN\tfalse\t");
                    }
                }
            }
            out.println("upstream OCTS(regions): " + dir.getName() + " " + events.size() + " events, " + args[1] + " runs");
        }
        System.exit(0);
    }

    private static Petrinet load(File f, Marking init) throws Exception {
        Petrinet net = PetrinetFactory.newPetrinet("net");
        Map<String, Place> places = new HashMap<>();
        Map<String, Transition> trans = new HashMap<>();
        for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
            String[] p = l.split(" ", 3);
            switch (p[0]) {
                case "place": places.put(p[1], net.addPlace(p[1])); break;
                case "trans": {
                    boolean tau = p[2].equals("-");
                    Transition t = net.addTransition(tau ? "tau " + p[1] : p[2]);
                    t.setInvisible(tau);
                    trans.put(p[1], t);
                    break;
                }
                case "arcPT": net.addArc(places.get(p[1]), trans.get(p[2])); break;
                case "arcTP": net.addArc(trans.get(p[1]), places.get(p[2])); break;
                case "init": init.add(places.get(p[1]), Integer.parseInt(p[2])); break;
                default:
            }
        }
        return net;
    }
}
