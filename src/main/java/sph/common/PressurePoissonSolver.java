package sph.common;

import java.util.Arrays;
import java.util.List;

/**
 * ISPHの圧力Poisson方程式の共通ソルバー。
 *
 * <p>Newton流体（{@code sph.newton.cavity}、{@code sph.newton.dambreak}）と
 * マイクロポーラ流体（{@code sph.micropolar.cavity}、
 * {@code sph.micropolar.dambreak}）で共通に使う。解く方程式は
 * 離散ラプラシアン L（-∇² の近似）に対する L p = rhs で、
 * 前処理付き共役勾配法（対角前処理）で解く。
 *
 * <p>未知数の集合（自由表面粒子 unknown=-1 で p=0、壁粒子 unknown=-2 で
 * Neumann条件）と右辺 rhs の組み立ては境界条件に依存するため、
 * 各ソルバー側で行い、ここへ渡す。Hiblerモデル（{@code sph.miz}）は
 * 圧力を状態方程式で陽に決めるため、このクラスは使わない。
 */
public final class PressurePoissonSolver {

    private int lastIterations = 0;
    private double lastResidual = 0.0;

    /** 直近の {@link #solve} の共役勾配法の反復回数。 */
    public int lastIterations() {
        return lastIterations;
    }

    /** 直近の {@link #solve} の相対残差（右辺ノルムが0なら残差そのもの）。 */
    public double lastResidual() {
        return lastResidual;
    }

    /**
     * 対角成分を組み立てる。壁粒子とのペアは Neumann条件（p_j = p_i）で
     * 寄与ゼロとする。
     */
    public static double[] assembleDiagonal(List<NeighborPair> pairs, int[] unknown, int m) {
        double[] diag = new double[m];
        for (NeighborPair pair : pairs) {
            if (unknown[pair.i] >= 0 && unknown[pair.j] != -2) {
                diag[unknown[pair.i]] += pair.k;
            }
            if (unknown[pair.j] >= 0 && unknown[pair.i] != -2) {
                diag[unknown[pair.j]] += pair.k;
            }
        }
        return diag;
    }

    /**
     * L p = rhs を前処理付き共役勾配法で解く。
     *
     * @param pairs        近傍ペア（ラプラシアン係数 k を含む）
     * @param unknown      粒子ごとの未知数番号。-1 は自由表面（p=0）、
     *                     -2 は壁（Neumann条件）
     * @param diag         {@link #assembleDiagonal} で組み立てた対角成分
     * @param rhs          右辺。平均ゼロ条件の場合はこの中で平均が差し引かれる
     * @param initialGuess 初期値（通常は前ステップの圧力）
     * @param meanZero     平均ゼロ条件で圧力の定数分を定める場合 true。
     *                     全壁Neumannの閉領域（キャビティ流れ）で使う
     * @param cgTol        共役勾配法の相対残差の許容値
     * @param cgMaxIter    共役勾配法の最大反復回数
     * @return 未知数番号順の圧力
     */
    public double[] solve(List<NeighborPair> pairs, int[] unknown,
                          double[] diag, double[] rhs,
                          double[] initialGuess, boolean meanZero,
                          double cgTol, int cgMaxIter) {
        int m = rhs.length;
        if (meanZero) {
            // 平均ゼロ条件: 右辺の平均を差し引いて可解条件を満たす。
            double rhsMean = 0.0;
            for (double value : rhs) {
                rhsMean += value;
            }
            rhsMean /= m;
            for (int i = 0; i < m; i++) {
                rhs[i] -= rhsMean;
            }
        }
        double[] x = new double[m];
        System.arraycopy(initialGuess, 0, x, 0, m);
        if (meanZero) {
            subtractMean(x);
        }
        double[] ax = new double[m];
        applyLaplacian(pairs, unknown, x, ax);
        double[] r = new double[m];
        double[] z = new double[m];
        double[] dir = new double[m];
        double rhsNorm = 0.0;
        double rz = 0.0;
        for (int i = 0; i < m; i++) {
            r[i] = rhs[i] - ax[i];
            z[i] = r[i] / diag[i];
            dir[i] = z[i];
            rhsNorm += rhs[i] * rhs[i];
            rz += r[i] * z[i];
        }
        rhsNorm = Math.sqrt(rhsNorm);
        double tolerance = cgTol * Math.max(rhsNorm, 1.0);
        double[] adir = new double[m];
        int iter = 0;
        double residual = norm(r);
        while (residual > tolerance && iter < cgMaxIter) {
            applyLaplacian(pairs, unknown, dir, adir);
            double dad = 0.0;
            for (int i = 0; i < m; i++) {
                dad += dir[i] * adir[i];
            }
            if (dad <= 0.0) {
                break; // 数値的な破綻。ここまでの解を使う。
            }
            double alphaCg = rz / dad;
            double rzNew = 0.0;
            for (int i = 0; i < m; i++) {
                x[i] += alphaCg * dir[i];
                r[i] -= alphaCg * adir[i];
                z[i] = r[i] / diag[i];
                rzNew += r[i] * z[i];
            }
            if (meanZero) {
                subtractMean(x);
            }
            double beta = rzNew / rz;
            for (int i = 0; i < m; i++) {
                dir[i] = z[i] + beta * dir[i];
            }
            rz = rzNew;
            iter++;
            residual = norm(r);
        }
        lastIterations = iter;
        lastResidual = (rhsNorm > 0.0) ? residual / rhsNorm : residual;
        return x;
    }

    /**
     * y = L x。L は -∇² の離散化。自由表面粒子（unknown=-1）では p=0、
     * 壁粒子（unknown=-2）とのペアは Neumann条件で寄与ゼロとする。
     */
    private void applyLaplacian(List<NeighborPair> pairs, int[] unknown,
                                double[] x, double[] y) {
        Arrays.fill(y, 0.0);
        for (NeighborPair pair : pairs) {
            int ui = unknown[pair.i];
            int uj = unknown[pair.j];
            if (ui == -2 || uj == -2) {
                continue;
            }
            double pi = (ui >= 0) ? x[ui] : 0.0;
            double pj = (uj >= 0) ? x[uj] : 0.0;
            if (ui >= 0) {
                y[ui] += pair.k * (pi - pj);
            }
            if (uj >= 0) {
                y[uj] += pair.k * (pj - pi);
            }
        }
    }

    private static void subtractMean(double[] v) {
        double mean = 0.0;
        for (double value : v) {
            mean += value;
        }
        mean /= v.length;
        for (int i = 0; i < v.length; i++) {
            v[i] -= mean;
        }
    }

    private static double norm(double[] v) {
        double sum = 0.0;
        for (double value : v) {
            sum += value * value;
        }
        return Math.sqrt(sum);
    }
}
