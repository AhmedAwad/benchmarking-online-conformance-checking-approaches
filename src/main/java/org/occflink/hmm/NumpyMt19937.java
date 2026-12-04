package org.occflink.hmm;

/**
 * Bit-compatible re-implementation of numpy's legacy global RNG
 * ({@code np.random.seed(int)} + {@code np.random.rand(...)}), i.e.
 * MT19937 seeded with {@code init_genrand(seed)} and 53-bit doubles
 * {@code ((a >>> 5) * 2^26 + (b >>> 6)) / 2^53}.
 *
 * Needed because HMMConf initialises its non-conforming matrices
 * (transcube_d, emitmat_d) with {@code np.random.seed(123); np.random.rand(...)}.
 * Reference values: seed 123 -&gt; 0.6964691855978616, 0.28613933495037946,
 * 0.2268514535642031, 0.5513147690828912 (checked in HmmDemoJob).
 */
final class NumpyMt19937 {
    private static final int N = 624, M = 397;
    private static final int MATRIX_A = 0x9908b0df, UPPER = 0x80000000, LOWER = 0x7fffffff;

    private final int[] mt = new int[N];
    private int mti;

    NumpyMt19937(long seed) {
        mt[0] = (int) seed;
        for (mti = 1; mti < N; mti++) {
            mt[mti] = 1812433253 * (mt[mti - 1] ^ (mt[mti - 1] >>> 30)) + mti;
        }
    }

    private int nextInt32() {
        int y;
        if (mti >= N) {
            int kk;
            for (kk = 0; kk < N - M; kk++) {
                y = (mt[kk] & UPPER) | (mt[kk + 1] & LOWER);
                mt[kk] = mt[kk + M] ^ (y >>> 1) ^ ((y & 1) != 0 ? MATRIX_A : 0);
            }
            for (; kk < N - 1; kk++) {
                y = (mt[kk] & UPPER) | (mt[kk + 1] & LOWER);
                mt[kk] = mt[kk + (M - N)] ^ (y >>> 1) ^ ((y & 1) != 0 ? MATRIX_A : 0);
            }
            y = (mt[N - 1] & UPPER) | (mt[0] & LOWER);
            mt[N - 1] = mt[M - 1] ^ (y >>> 1) ^ ((y & 1) != 0 ? MATRIX_A : 0);
            mti = 0;
        }
        y = mt[mti++];
        y ^= (y >>> 11);
        y ^= (y << 7) & 0x9d2c5680;
        y ^= (y << 15) & 0xefc60000;
        y ^= (y >>> 18);
        return y;
    }

    /** numpy random_sample(): uniform double in [0, 1). */
    double nextDouble() {
        long a = (nextInt32() & 0xffffffffL) >>> 5;
        long b = (nextInt32() & 0xffffffffL) >>> 6;
        return (a * 67108864.0 + b) / 9007199254740992.0;
    }
}
