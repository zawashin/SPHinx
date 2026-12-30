package sph.common;

/**
 * キュービックスプラインカーネル（2次元、規格化定数 \(\sigma = 10/(7\pi)\)）。
 * 台半径は \(2h\) です。ISPH（Newton流体・マイクロポーラ流体）で使います。
 */
public final class CubicSplineKernel extends SphKernel {

    public CubicSplineKernel(double h) {
        super(h);
    }

    @Override
    public double w(double r) {
        double q = r / h;
        if (q >= 2.0) {
            return 0.0;
        }
        double sigma = 10.0 / (7.0 * Math.PI) / (h * h);
        if (q < 1.0) {
            return sigma * (1.0 - 1.5 * q * q + 0.75 * q * q * q);
        }
        double t = 2.0 - q;
        return sigma * 0.25 * t * t * t;
    }

    @Override
    public double dwdr(double r) {
        double q = r / h;
        if (q >= 2.0 || r == 0.0) {
            return 0.0;
        }
        double sigma = 10.0 / (7.0 * Math.PI) / (h * h * h);
        if (q < 1.0) {
            return sigma * (-3.0 * q + 2.25 * q * q);
        }
        double t = 2.0 - q;
        return sigma * (-0.75 * t * t);
    }

    @Override
    public double supportRadius() {
        return 2.0 * h;
    }
}
