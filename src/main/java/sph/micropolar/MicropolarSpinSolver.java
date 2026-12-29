package sph.micropolar;

import java.util.Arrays;

/**
 * スピン omega の陰的更新。
 *
 * <p>ell = dx / 10、I = ell^2 / 10 では、スピン拡散と相対回転緩和が
 * 速度場より速い。そこで拡散項と結合項を後退Eulerで扱い、
 * Jacobi前処理付き共役勾配法で解く。壁粒子では omega = 0 とする。
 * 自由表面側に不足する近傍は寄与させず、偶応力ゼロの近似とする。</p>
 *
 * <p>pairK は既存ISPHの圧力ラプラシアン係数で、
 * -laplacian f_i ≒ sum_j pairK_ij (f_i - f_j) を与える。</p>
 */
public final class MicropolarSpinSolver {
    private MicropolarSpinSolver() {
    }

    public static double[] solve(int fluidCount, int[] pairI, int[] pairJ,
                                 double[] pairK, boolean[] wall,
                                 double[] omega, double[] vorticity,
                                 double dt, double rho,
                                 MicropolarParameters parameters) {
        if (pairI.length != pairJ.length || pairI.length != pairK.length) {
            throw new IllegalArgumentException("近傍ペア配列の長さが一致しません");
        }
        double diffusion = parameters.spinDiffusion(rho);
        double relaxation = parameters.spinRelaxationRate(rho);
        double diffusionScale = dt * diffusion;

        double[] diag = new double[fluidCount];
        double[] rhs = new double[fluidCount];
        Arrays.fill(diag, 1.0 + dt * relaxation);
        for (int i = 0; i < fluidCount; i++) {
            rhs[i] = omega[i] + 0.5 * dt * relaxation * vorticity[i];
        }
        for (int pair = 0; pair < pairI.length; pair++) {
            int i = pairI[pair];
            int j = pairJ[pair];
            double coeff = diffusionScale * pairK[pair];
            if (i < fluidCount) {
                diag[i] += coeff;
                if (wall[j]) {
                    rhs[i] += coeff * omega[j]; // 壁では通常 omega[j] = 0
                }
            }
            if (j < fluidCount) {
                diag[j] += coeff;
                if (wall[i]) {
                    rhs[j] += coeff * omega[i];
                }
            }
        }

        double[] x = Arrays.copyOf(omega, fluidCount);
        double[] ax = new double[fluidCount];
        apply(pairI, pairJ, pairK, fluidCount, diffusionScale, diag, x, ax);
        double[] r = new double[fluidCount];
        double[] z = new double[fluidCount];
        double[] direction = new double[fluidCount];
        double rhsNormSquared = 0.0;
        double rz = 0.0;
        for (int i = 0; i < fluidCount; i++) {
            r[i] = rhs[i] - ax[i];
            z[i] = r[i] / diag[i];
            direction[i] = z[i];
            rhsNormSquared += rhs[i] * rhs[i];
            rz += r[i] * z[i];
        }
        double tolerance = 1.0e-10 * Math.max(1.0, Math.sqrt(rhsNormSquared));
        double[] aDirection = new double[fluidCount];
        for (int iter = 0; iter < 2000 && norm(r) > tolerance; iter++) {
            apply(pairI, pairJ, pairK, fluidCount, diffusionScale, diag,
                    direction, aDirection);
            double denominator = dot(direction, aDirection);
            if (!(denominator > 0.0)) {
                break;
            }
            double alpha = rz / denominator;
            double rzNew = 0.0;
            for (int i = 0; i < fluidCount; i++) {
                x[i] += alpha * direction[i];
                r[i] -= alpha * aDirection[i];
                z[i] = r[i] / diag[i];
                rzNew += r[i] * z[i];
            }
            if (rz == 0.0) {
                break;
            }
            double beta = rzNew / rz;
            for (int i = 0; i < fluidCount; i++) {
                direction[i] = z[i] + beta * direction[i];
            }
            rz = rzNew;
        }
        return x;
    }

    private static void apply(int[] pairI, int[] pairJ, double[] pairK,
                              int fluidCount, double diffusionScale,
                              double[] diag, double[] x, double[] y) {
        for (int i = 0; i < fluidCount; i++) {
            y[i] = diag[i] * x[i];
        }
        for (int pair = 0; pair < pairI.length; pair++) {
            int i = pairI[pair];
            int j = pairJ[pair];
            double coeff = diffusionScale * pairK[pair];
            if (i < fluidCount && j < fluidCount) {
                y[i] -= coeff * x[j];
                y[j] -= coeff * x[i];
            }
        }
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0.0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    private static double norm(double[] a) {
        return Math.sqrt(dot(a, a));
    }
}
