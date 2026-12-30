package sph.common;

/**
 * 近傍ペア。dx, dy は x_i - x_j、grad は ∇_i W_ij。
 *
 * <p>Newton流体（{@code sph.newton}）とマイクロポーラ流体
 * （{@code sph.micropolar}）のソルバーで共通に使う。
 */
public final class NeighborPair {
    public int i, j;
    public double dx, dy;
    public double gradX, gradY;
    public double w; // W_ij
    public double k; // ラプラシアン係数 K_ij (>= 0)
}
