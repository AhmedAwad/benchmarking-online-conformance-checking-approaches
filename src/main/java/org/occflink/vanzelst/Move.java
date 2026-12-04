package org.occflink.vanzelst;

/**
 * Ported from org.processmining.onlineconformance.models.Move.
 * L = event label type, T = transition type.
 */
public interface Move<L, T> {
    double getCost();

    L getEventLabel();

    T getTransition();

    Type getType();

    enum Type {
        MOVE_SYNC,
        MOVE_MODEL,
        MOVE_LABEL
    }

    class NaiveImpl<L, T> implements Move<L, T> {
        private final L logMove;
        private final T modelMove;
        private final double cost;
        private final Type type;

        public NaiveImpl(L logMove, T modelMove, double cost) {
            this.logMove = logMove;
            this.modelMove = modelMove;
            this.cost = cost;
            this.type = logMove == null ? Type.MOVE_MODEL : (modelMove == null ? Type.MOVE_LABEL : Type.MOVE_SYNC);
        }

        @Override public double getCost() { return cost; }
        @Override public L getEventLabel() { return logMove; }
        @Override public T getTransition() { return modelMove; }
        @Override public Type getType() { return type; }

        @Override
        public String toString() {
            return "(" + (logMove == null ? ">>" : logMove.toString()) + ","
                    + (modelMove == null ? ">>" : modelMove.toString()) + "):" + cost;
        }
    }

    class Factory {
        public static <L, T> Move<L, T> construct(L logMove, T modelMove, double cost) {
            return new NaiveImpl<>(logMove, modelMove, cost);
        }
    }
}
