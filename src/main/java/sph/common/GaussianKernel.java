package sph.common;

/**
 * ガウス型カーネル（2次元）。
 * \(W(r,h) = \exp(-(r/h)^2)/(\pi h^2)\) で、Hibler流氷モデルで使います。
 *
 * <p>厳密には台が無限のため、実用上の打切り半径を
 * {@code cutoffFactor * h}（既定 \(3h\)）として返します。
 * {@link #w(double)} 自体は打切りをせず、打切りは呼び出し側の
 * 距離判定で行います（従来の実装と同じ扱いです）。
 */
public final class GaussianKernel extends SphKernel {

    private final double cutoffFactor;

    public GaussianKernel(double h) {
        this(h, 3.0);
    }

    public GaussianKernel(double h, double cutoffFactor) {
        super(h);
        if (!(cutoffFactor > 0.0)) {
            throw new IllegalArgumentException(
                    "cutoffFactor must be positive: " + cutoffFactor);
        }
        this.cutoffFactor = cutoffFactor;
    }

    @Override
    public double w(double r) {
        double q = r / h;
        return Math.exp(-q * q) / (Math.PI * h * h);
    }

    @Override
    public double dwdr(double r) {
        return -2.0 * r / (h * h) * w(r);
    }

    @Override
    public double supportRadius() {
        return cutoffFactor * h;
    }
}
