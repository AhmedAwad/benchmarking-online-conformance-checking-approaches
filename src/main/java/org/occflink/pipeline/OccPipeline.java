package org.occflink.pipeline;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;

/**
 * Assembles the OCC pipeline: event source -> key by case id ->
 * pluggable conformance checker operator -> signal sink.
 */
public final class OccPipeline {

    private OccPipeline() {}

    public static DataStream<ConformanceSignal> build(DataStream<OccEvent> events,
                                                      AlgorithmFactory algorithmFactory,
                                                      int parallelism) {
        return build(events, new OccCheckerFunction(algorithmFactory), parallelism);
    }

    /** Same pipeline with a caller-supplied checker operator (e.g. the instrumented benchmark one). */
    public static DataStream<ConformanceSignal> build(DataStream<OccEvent> events,
                                                      OccCheckerFunction checker,
                                                      int parallelism) {
        return events
                .keyBy(event -> event.caseId)
                .process(checker)
                .name("conformance-checker")
                .setParallelism(parallelism);
    }

    /** Socket-text source of CSV events (caseId,activity[,timestamp]) on localhost. */
    public static StreamExecutionEnvironment socketCsvEnv(String host, int port,
                                                          AlgorithmFactory algorithmFactory,
                                                          int parallelism) throws Exception {
        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        DataStream<String> lines = env.socketTextStream(host, port);
        DataStream<OccEvent> events = lines.map(OccEvent::fromCsv).name("csv-events");
        build(events, algorithmFactory, parallelism).print();
        return env;
    }
}
