package org.occflink.api;

import java.io.Serializable;

/**
 * A single process event as defined by the survey's Definition 3
 * (symbolic level: activity + case + timestamp).
 */
public class OccEvent implements Serializable {
    public final String caseId;
    public final String activity;
    public final long timestamp; // event time, epoch millis; 0 if unknown

    public OccEvent(String caseId, String activity, long timestamp) {
        this.caseId = caseId;
        this.activity = activity;
        this.timestamp = timestamp;
    }

    @Override
    public String toString() {
        return caseId + "|" + activity + "|" + timestamp;
    }

    /** Simple CSV parser: caseId,activity[,timestamp] */
    public static OccEvent fromCsv(String line) {
        String[] parts = line.split(",");
        long ts = parts.length > 2 ? Long.parseLong(parts[2].trim()) : 0L;
        return new OccEvent(parts[0].trim(), parts[1].trim(), ts);
    }
}
