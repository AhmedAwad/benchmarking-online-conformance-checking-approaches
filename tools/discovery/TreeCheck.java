import org.occflink.api.AlgorithmFactory;
import org.occflink.bench.scenario.AlgorithmSuite;
import org.occflink.bench.scenario.ProcessTree;
import org.occflink.bench.scenario.ReferenceModel;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.*;

/** Builds a harness ReferenceModel from an exported IM tree and checks which approaches prepare. */
public class TreeCheck {
    static String s; static int i;

    public static void main(String[] args) throws Exception {
        for (String path : args) {
            s = new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8).trim(); i = 0;
            String name = Paths.get(path).getFileName().toString().replace(".tree", "");
            ProcessTree t = parse();
            ReferenceModel m;
            try {
                m = new ReferenceModel(name, t);
            } catch (Throwable e) {
                System.out.println(name + ": ReferenceModel FAILED: " + e);
                continue;
            }
            System.out.println(name + ": " + m + " | alphabet " + m.alphabet.size() + ", transitions "
                    + m.net.getTransitions().size() + ", language " + m.language.size()
                    + ", declare " + m.declare.size() + ", cyclic " + m.cyclic);
            Map<String, AlgorithmFactory> suite = AlgorithmSuite.build(m, m.language);
            ExecutorService ex = Executors.newSingleThreadExecutor(r -> { Thread th = new Thread(r); th.setDaemon(true); return th; });
            for (Map.Entry<String, AlgorithmFactory> e : suite.entrySet()) {
                long t0 = System.nanoTime();
                Future<String> f = ex.submit(() -> AlgorithmSuite.applicability(e.getKey(), e.getValue(), m));
                String r;
                try { r = f.get(120, TimeUnit.SECONDS); }
                catch (TimeoutException te) { r = "TIMEOUT 120s"; f.cancel(true); ex.shutdownNow();
                    ex = Executors.newSingleThreadExecutor(rr -> { Thread th = new Thread(rr); th.setDaemon(true); return th; }); }
                System.out.printf("   %-12s %s (%.1fs)%n", e.getKey(), r == null ? "ok" : r, (System.nanoTime() - t0) / 1e9);
            }
        }
    }

    static void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }

    static ProcessTree parse() {
        ws();
        if (s.charAt(i) == '"') {
            StringBuilder b = new StringBuilder(); i++;
            while (s.charAt(i) != '"') {
                char c = s.charAt(i++);
                if (c == '\\') {
                    char n = s.charAt(i++);
                    if (n == 'u') { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
                    else b.append(n);
                } else b.append(c);
            }
            i++;
            return ProcessTree.act(b.toString());
        }
        int j = i;
        while (Character.isLetter(s.charAt(i))) i++;
        String op = s.substring(j, i);
        if (op.equals("tau")) return ProcessTree.tau();
        ws(); i++; // (
        List<ProcessTree> ch = new ArrayList<>();
        while (true) {
            ch.add(parse()); ws();
            char c = s.charAt(i++);
            if (c == ')') break;
        }
        ProcessTree[] a = ch.toArray(new ProcessTree[0]);
        switch (op) {
            case "seq": return ProcessTree.seq(a);
            case "xor": return ProcessTree.xor(a);
            case "and": return ProcessTree.and(a);
            case "loop":
                if (a.length != 2) throw new IllegalArgumentException("loop with " + a.length + " children");
                return ProcessTree.loop(a[0], a[1]);
            default: throw new IllegalArgumentException(op);
        }
    }
}
