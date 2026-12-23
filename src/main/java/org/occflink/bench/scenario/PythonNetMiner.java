package org.occflink.bench.scenario;

import org.occflink.bench.MineInPipeline.MinedNet;
import org.occflink.bench.MineInPipeline.NetMiner;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Discovers the net of the learning traces by calling the mining program
 * (tools/discovery/mine_net.py: pm4py's Inductive Miner) as a child process
 * of the task that hosts the preparation operator. The traces are handed
 * over in a file, in the harness's proxy form, and the tree comes back in a
 * file, in the harness's text form.
 *
 * System properties (read where the miner is created, i.e. in the driver):
 *   occ.python       the interpreter, default python3
 *   occ.minerScript  the program, default tools/discovery/mine_net.py
 *   occ.minerLimitS  limit on one call in seconds, default 3600
 */
public final class PythonNetMiner implements NetMiner {
    private static final long serialVersionUID = 1L;

    private final String python, script;
    private final double noise;
    private final long limitSeconds;

    public PythonNetMiner(double noise) {
        this.python = System.getProperty("occ.python", "python3");
        this.script = System.getProperty("occ.minerScript", "tools/discovery/mine_net.py");
        this.limitSeconds = Long.getLong("occ.minerLimitS", 3600L);
        this.noise = noise;
    }

    @Override
    public MinedNet mine(List<List<String>> learningTraces) throws Exception {
        Path dir = Files.createTempDirectory("occ-mine");
        Path traces = dir.resolve("learning.proxy"), tree = dir.resolve("net.tree"), log = dir.resolve("miner.log");
        try {
            Files.write(traces, ScenarioStream.proxyText(learningTraces).getBytes(StandardCharsets.UTF_8));
            Process p = new ProcessBuilder(Arrays.asList(python, "-I", script, traces.toString(),
                    String.format(Locale.ROOT, "%s", noise), tree.toString()))
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!p.waitFor(limitSeconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("the miner did not finish within " + limitSeconds + " s");
            }
            String said = Files.exists(log) ? new String(Files.readAllBytes(log), StandardCharsets.UTF_8).trim() : "";
            if (p.exitValue() != 0 || !Files.exists(tree)) {
                throw new IllegalStateException("the miner failed with exit code " + p.exitValue() + ": " + tail(said));
            }
            MinedNet net = new MinedNet();
            net.tree = new String(Files.readAllBytes(tree), StandardCharsets.UTF_8).trim();
            Matcher m = Pattern.compile("minerMs=([0-9.]+) importMs=([0-9.]+) (\\S+)").matcher(said);
            if (m.find()) {
                net.minerMs = Double.parseDouble(m.group(1));
                net.loadMs = Double.parseDouble(m.group(2));
                net.info = m.group(3);
            }
            return net;
        } finally {
            for (File f : new File[] {traces.toFile(), tree.toFile(), log.toFile(), dir.toFile()}) f.delete();
        }
    }

    private static String tail(String s) {
        return s.length() <= 400 ? s : s.substring(s.length() - 400);
    }

    /** True when the full pipeline is to mine in the job (-Docc.mineInJob=true) and not to look the net up. */
    public static boolean enabled() {
        return Boolean.getBoolean("occ.mineInJob");
    }

    /** The reference model of these traces, mined now with the threshold of -Docc.minerNoise. */
    public static ReferenceModel mineModel(List<List<String>> traces) throws Exception {
        String noise = System.getProperty("occ.minerNoise");
        if (noise == null) throw new IllegalStateException("occ.mineInJob needs -Docc.minerNoise=<threshold>");
        MinedNet net = new PythonNetMiner(Double.parseDouble(noise)).mine(traces);
        return new ReferenceModel("IM(mined in the job)", ProcessTree.parse(net.tree));
    }
}
