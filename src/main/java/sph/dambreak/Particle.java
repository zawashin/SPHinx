package sph.dambreak;

/** SPH粒子。流体粒子と壁粒子の両方に使う。 */
public class Particle {
    Vector2 x;      // 座標 [m]
    Vector2 v;      // 速度 [m/s]
    Vector2 a;      // 加速度 [m/s^2]（圧力補正加速度を保持する）
    double rho;     // 密度 [kg/m^3]
    double p;       // 圧力 [Pa]
    double m;       // 質量（2次元では単位厚さ当たり）[kg/m]
    double h;       // 平滑化長さ [m]
    double Vol;     // 体積（2次元では単位厚さ当たりの面積）[m^2]
    boolean wall;   // 壁粒子ならtrue

    public Particle(double x, double y, double mass, double volume,
                    double smoothingLength, boolean wall) {
        this.x = new Vector2(x, y);
        this.v = new Vector2();
        this.a = new Vector2();
        this.rho = (volume > 0.0) ? mass / volume : 0.0;
        this.p = 0.0;
        this.m = mass;
        this.h = smoothingLength;
        this.Vol = volume;
        this.wall = wall;
    }
}
