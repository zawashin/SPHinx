package sph.miz;

import numcore.sph2d.Particle;

/**
 * 連続体海氷のSPH粒子。ISPHの {@link Particle} を継承し、
 * 応力・ひずみ速度・粘性など海氷モデル固有の量を追加する。
 *
 * <p>応力は圧縮を正とする（Gutfraind &amp; Savage 1997 の符号規約）。
 * {@code p} は圧力 \(P\) [Pa]、{@code rho} は氷盤密度 [kg/m^3]、
 * {@code m} は単位厚さ当たりの質量 [kg/m] である。</p>
 */
public class IceParticle extends Particle {
    double sigmaXX;   // 応力成分 [Pa]（圧縮正）
    double sigmaYY;
    double sigmaXY;
    double epsXX;     // ひずみ速度成分 [1/s]
    double epsYY;
    double epsXY;
    double eta;       // せん断粘性 [Pa s]
    double drhoDt;    // 密度の時間微分 [kg/m^3/s]
    int column;       // 初期配置の列番号（x方向、0..15）。断面プロファイル用
    int row;          // 初期配置の行番号（y方向、0..15）

    public IceParticle(double x, double y, double mass, double volume,
                       double smoothingLength, int column, int row) {
        super(x, y, mass, volume, smoothingLength, false);
        this.column = column;
        this.row = row;
    }
}
