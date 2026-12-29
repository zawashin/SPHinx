package sph.micropolar;

import java.util.Locale;

/** マイクロポーラ物性値とスピン陰解法の自己検証。 */
public final class MicropolarSelfTest {
    private MicropolarSelfTest() {
    }

    public static void main(String[] args) {
        double dx = 0.02;
        double rho = 1000.0;
        double nu = 0.01;
        MicropolarParameters p = MicropolarParameters.from(dx, rho, nu, 0.1, 1.0);
        double boundaryLayer = Math.sqrt(
                p.gamma1 * (p.mu + p.muR) / (4.0 * p.mu * p.muR));
        assertClose("ell", p.ell, 0.002, 1.0e-15);
        assertClose("boundary layer", boundaryLayer, p.ell, 1.0e-15);
        assertClose("microinertia", p.microInertia, p.ell * p.ell / 10.0, 1.0e-18);

        // 近傍なしでは、後退Eulerの緩和式そのものになる。
        double dt = 0.006;
        double[] relaxed = MicropolarSpinSolver.solve(
                1, new int[0], new int[0], new double[0], new boolean[] {false},
                new double[] {0.0}, new double[] {-2.0}, dt, rho, p);
        double rate = p.spinRelaxationRate(rho);
        double expected = -dt * rate / (1.0 + dt * rate);
        assertClose("spin relaxation", relaxed[0], expected, 1.0e-12);

        // 渦度を 2 omega に合わせると結合項は消え、拡散だけが残る。
        // 両端の壁 omega=0 により、中央のスピンは減衰し、左右対称を保つ。
        double[] omega = {1.0, 1.0, 1.0, 0.0, 0.0};
        double[] vorticity = {2.0, 2.0, 2.0, 0.0, 0.0};
        boolean[] wall = {false, false, false, true, true};
        int[] pairI = {3, 0, 1, 2};
        int[] pairJ = {0, 1, 2, 4};
        double k = 1.0 / (dx * dx);
        double[] pairK = {k, k, k, k};
        double[] diffused = MicropolarSpinSolver.solve(
                3, pairI, pairJ, pairK, wall, omega, vorticity, dt, rho, p);
        if (!(diffused[1] < 1.0 && diffused[1] > 0.0)) {
            throw new AssertionError("spin diffusion did not decay: " + diffused[1]);
        }
        assertClose("spin diffusion symmetry", diffused[0], diffused[2], 1.0e-12);

        MicropolarParameters newtonian =
                MicropolarParameters.from(dx, rho, nu, 0.1, 0.0);
        assertClose("Newtonian muR", newtonian.muR, 0.0, 0.0);
        assertClose("Newtonian gamma1", newtonian.gamma1, 0.0, 0.0);

        System.out.printf(Locale.ROOT,
                "micropolar self-test OK: ell=%.6f m gamma1=%.6g I=%.6g "
                        + "relaxedOmega=%.6f diffusedOmega=%.6f%n",
                p.ell, p.gamma1, p.microInertia, relaxed[0], diffused[1]);
    }

    private static void assertClose(String name, double actual, double expected,
                                    double tolerance) {
        if (!(Math.abs(actual - expected) <= tolerance)) {
            throw new AssertionError(name + ": actual=" + actual
                    + " expected=" + expected);
        }
    }
}
