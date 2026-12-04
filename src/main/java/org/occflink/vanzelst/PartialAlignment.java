package org.occflink.vanzelst;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Ported from org.processmining.onlineconformance.models.PartialAlignment.
 * L = event label type, T = transition type, S = model state type.
 */
public interface PartialAlignment<L, T, S> extends List<Move<L, T>> {

    double getCost();

    List<L> projectOnLabels();

    List<T> projectOnModel();

    State<S, L, T> getState();

    boolean isPrefixAlignment(List<L> labels);

    boolean isAlignment(List<L> labels, Collection<S> finalStates);

    interface State<S, L, T> {
        int getNumLabelsExplained();

        Move<L, T> getParentMove();

        State<S, L, T> getParentState();

        S getStateInModel();

        class Impl<S, L, T> implements State<S, L, T> {
            private final int labs;
            private final Move<L, T> move;
            private final State<S, L, T> parent;
            private final S state;

            public Impl(S state, int labs, State<S, L, T> parent, Move<L, T> move) {
                this.state = state;
                this.labs = labs;
                this.parent = parent;
                this.move = move;
            }

            @Override public int getNumLabelsExplained() { return labs; }
            @Override public Move<L, T> getParentMove() { return move; }
            @Override public State<S, L, T> getParentState() { return parent; }
            @Override public S getStateInModel() { return state; }

            @Override
            public boolean equals(Object o) {
                if (!(o instanceof State)) return false;
                State<?, ?, ?> cast = (State<?, ?, ?>) o;
                return cast.getStateInModel().equals(getStateInModel())
                        && cast.getNumLabelsExplained() == getNumLabelsExplained();
            }

            @Override
            public int hashCode() {
                return 31 * getStateInModel().hashCode() + 37 * getNumLabelsExplained();
            }

            @Override
            public String toString() {
                return "(labels: " + getNumLabelsExplained() + ", state_in_model: "
                        + getStateInModel() + ",  move: " + getParentMove() + ")";
            }
        }

        /**
         * Root of a revived (forgotten) case: the case's last marking with no
         * parent and a move carrying the cost of its forgotten prefix. From
         * Zaman's ConstrainedDataOCC copy of PartialAlignment (the eviction
         * policy tells it apart from an ordinary root by its class).
         */
        class NullParentState<S, L, T> implements State<S, L, T> {
            private final int labs;
            private final Move<L, T> move;
            private final S state;

            public NullParentState(S state, int labs, Move<L, T> move) {
                this.state = state;
                this.labs = labs;
                this.move = move;
            }

            @Override public int getNumLabelsExplained() { return labs; }
            @Override public Move<L, T> getParentMove() { return move; }
            @Override public State<S, L, T> getParentState() { return null; }
            @Override public S getStateInModel() { return state; }

            @Override
            public boolean equals(Object o) {
                if (!(o instanceof State)) return false;
                State<?, ?, ?> cast = (State<?, ?, ?>) o;
                return cast.getStateInModel().equals(getStateInModel())
                        && cast.getNumLabelsExplained() == getNumLabelsExplained();
            }

            @Override
            public int hashCode() {
                return 31 * getStateInModel().hashCode() + 37 * getNumLabelsExplained();
            }

            @Override
            public String toString() {
                return "(labels: " + getNumLabelsExplained() + ", state_in_model: "
                        + getStateInModel() + ",  move: " + getParentMove() + ")";
            }
        }

        class Factory {
            public static <S, L, T> State<S, L, T> construct(S state, int labs, State<S, L, T> parent, Move<L, T> move) {
                return new Impl<>(state, labs, parent, move);
            }

            /** Zaman (ConstrainedDataOCC): a parentless root carrying a residual-cost move. */
            public static <S, L, T> State<S, L, T> construct(S state, int labs, Move<L, T> move) {
                return new NullParentState<>(state, labs, move);
            }
        }
    }

    class NaiveImpl<L, T, S> extends ArrayList<Move<L, T>> implements PartialAlignment<L, T, S> {
        private static final long serialVersionUID = -5482051097110300943L;
        private final List<L> projL = new ArrayList<>();
        private final List<T> projT = new ArrayList<>();
        private final double cost;
        private final State<S, L, T> state;

        public NaiveImpl(List<Move<L, T>> alignment, double cost, State<S, L, T> correspondingState) {
            super.addAll(alignment);
            for (Move<L, T> m : this) {
                L l = m.getEventLabel();
                if (l != null) projL.add(l);
                T t = m.getTransition();
                if (t != null) projT.add(t);
            }
            this.cost = cost;
            this.state = correspondingState;
        }

        @Override public double getCost() { return cost; }
        @Override public List<L> projectOnLabels() { return projL; }
        @Override public List<T> projectOnModel() { return projT; }
        @Override public State<S, L, T> getState() { return state; }

        @Override
        public boolean isPrefixAlignment(List<L> ls) {
            return projectOnLabels().equals(ls);
        }

        @Override
        public boolean isAlignment(List<L> ls, Collection<S> finalStates) {
            return isPrefixAlignment(ls) && finalStates.contains(getState().getStateInModel());
        }

        @Override
        public String toString() {
            return super.toString() + " (" + getCost() + ")";
        }
    }

    class Factory {
        public static <S, L, T> PartialAlignment<L, T, S> construct(State<S, L, T> state) {
            List<Move<L, T>> alignment = new ArrayList<>();
            State<S, L, T> s = state;
            if (s.getParentMove() != null) {
                alignment.add(s.getParentMove());
            }
            double costs = s.getParentMove() != null ? s.getParentMove().getCost() : 0.0;
            while (s.getParentState() != null && s.getParentState().getParentMove() != null) {
                s = s.getParentState();
                alignment.add(0, s.getParentMove());
                costs += s.getParentMove().getCost();
            }
            return new NaiveImpl<>(alignment, costs, state);
        }
    }
}
