package sph.common;

/**
 * SPHカーネルの抽象クラス（2次元）。
 *
 * <p>平滑化長 {@code h} を保持し、カーネル関数 \(W(r,h)\) と
 * その動径微分 \(dW/dr\)、台半径（これより外では \(W=0\) とみなす距離）を
 * 与えます。新しいカーネル（5次スプライン、Wendland型など）は
 * このクラスを継承して追加できます。ソルバー側は具象クラスを
 * 差し替えるだけで済みます。
 *
 * <p>規格化は2次元で \(\int W\,dA = 1\) を満たす形を前提とします。
 * 打切り半径の外で厳密に0でないカーネル（ガウス型など）は、
 * 実用上の打切り半径を {@link #supportRadius()} で返します。
 */
public abstract class SphKernel {

    /** 平滑化長 h [m]。 */
    protected final double h;

    protected SphKernel(double h) {
        if (!(h > 0.0)) {
            throw new IllegalArgumentException("h must be positive: " + h);
        }
        this.h = h;
    }

    /** 平滑化長 h を返します。 */
    public final double h() {
        return h;
    }

    /** カーネル関数 \(W(r,h)\) を返します。 */
    public abstract double w(double r);

    /** 動径微分 \(dW/dr\) を返します。\(r=0\) では0です。 */
    public abstract double dwdr(double r);

    /** 台半径。これより外ではカーネルの寄与を無視します。 */
    public abstract double supportRadius();

    /**
     * カーネル勾配のx成分 \(\partial W/\partial x_i\) を返します。
     * {@code dx = x_i - x_j}、{@code r = |x_i - x_j|} です。
     */
    public final double gradX(double dx, double r) {
        return r == 0.0 ? 0.0 : dwdr(r) * dx / r;
    }

    /** カーネル勾配のy成分。{@link #gradX} と同じ規約です。 */
    public final double gradY(double dy, double r) {
        return r == 0.0 ? 0.0 : dwdr(r) * dy / r;
    }
}
