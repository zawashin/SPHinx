package sph.micropolar;

/**
 * 2次元線形マイクロポーラ流体の物性値。
 *
 * <p>運動量式とスピン式は次の形を用いる。</p>
 *
 * <pre>
 * rho du/dt = -grad p + mu laplacian u
 *             + muR curl(2 omega - curl u) + rho g
 * rho I domega/dt = gamma1 laplacian omega
 *                   - 2 muR (2 omega - curl u)
 * </pre>
 *
 * <p>特性長さ ell は、壁近傍のスピン境界層厚さとして
 * ell^2 = gamma1 (mu + muR) / (4 mu muR)
 * を満たすよう gamma1 を定める。既定では ell = dx / 10、
 * muR / mu = 1、回転慣性は I = ell^2 / 10 である。</p>
 */
public final class MicropolarParameters {
    public final double dx;
    public final double ell;
    public final double ellRatio;
    public final double mu;
    public final double muR;
    public final double muRRatio;
    public final double gamma1;
    public final double microInertia;

    private MicropolarParameters(double dx, double ell, double ellRatio,
                                 double mu, double muR, double muRRatio,
                                 double gamma1, double microInertia) {
        this.dx = dx;
        this.ell = ell;
        this.ellRatio = ellRatio;
        this.mu = mu;
        this.muR = muR;
        this.muRRatio = muRRatio;
        this.gamma1 = gamma1;
        this.microInertia = microInertia;
    }

    public static MicropolarParameters from(double dx, double rho, double nu,
                                            double ellRatio, double muRRatio) {
        if (!(dx > 0.0) || !(rho > 0.0) || !(nu >= 0.0)
                || !(ellRatio > 0.0) || !(muRRatio >= 0.0)) {
            throw new IllegalArgumentException(
                    "dx, rho, ellRatio は正、nu と muRRatio は非負でなければなりません");
        }
        double ell = ellRatio * dx;
        double mu = rho * nu;
        double muR = muRRatio * mu;
        double gamma1 = (mu > 0.0 && muR > 0.0)
                ? 4.0 * mu * muR * ell * ell / (mu + muR)
                : 0.0;
        double microInertia = ell * ell / 10.0;
        return new MicropolarParameters(dx, ell, ellRatio, mu, muR, muRRatio,
                gamma1, microInertia);
    }

    /** スピン拡散係数 gamma1 / (rho I) [m^2/s]。 */
    public double spinDiffusion(double rho) {
        return gamma1 / (rho * microInertia);
    }

    /** 相対回転の緩和率 4 muR / (rho I) [1/s]。 */
    public double spinRelaxationRate(double rho) {
        return 4.0 * muR / (rho * microInertia);
    }

    public boolean enabled() {
        return muR > 0.0;
    }
}
