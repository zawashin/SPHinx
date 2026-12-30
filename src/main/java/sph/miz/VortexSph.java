package sph.miz;

import sph.common.CsvMeta;

import sph.common.GaussianKernel;
import sph.common.SphKernel;

import java.awt.GraphicsEnvironment;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import numcore.sph2d.Line;
import numcore.sph2d.Particle;
import numcore.Vector2;

/**
 * Gutfraind &amp; Savage (1997) の渦風問題の連続体SPH追試（Fig.10・11）。
 *
 * <p>条件は論文 p.12658: 30×30=900粒子、\(\Delta=6\) km、初期速度0、
 * 状態方程式（26）の \(\gamma=19\) kPa、\(\rho_{\max}=1.2\rho_0\)、
 * \(\sin\phi=0.4\)、\(\tilde h=0.8\)、\(\Delta t=69\) s、60日、
 * Mohr-Coulomb粘塑性。時計回り渦風は式(33)
 * \(V_{\theta a}=-kr/(r^2+k')\)、\(k=187\)、\(k'=20\)
 * （\(r\) は km、\(V_{\theta a}\) は m/s）です。</p>
 *
 * <p>Fig.9の風速曲線（最大約35 m/s、\(r\approx8\) km）は式(33)と
 * 記載パラメータから得る最大20.9 m/s（\(r\approx4.5\) km）と
 * 一致しません。半解析解（36)-(38)を積分すると、式(33)の風速では
 * Fig.11の速度・圧力分布とほぼ一致し、Fig.9に合わせた風速では
 * 約3倍大きくなります。したがって式(33)と記載パラメータを正とし、
 * Fig.9の曲線側の誤りとみなします（{@code --wind-k 560 --wind-kp 64}
 * でFig.9近似の追加感度も実行できます）。</p>
 *
 * <p>SPH離散化・構成則・状態方程式は直線MIZの {@link MizSph} と共通で、
 * {@link Vector2}、{@link Particle}、{@link IceParticle}、
 * 近傍探索グリッド、スナップショット受け渡しを流用します。
 * 壁・周期境界はなく、自由表面のみです。\(\eta_{\max}\) は論文未記載のため
 * MIZと同じ3水準で感度を調べます。</p>
 */
public class VortexSph implements Runnable {

    // ---- 論文の条件（p.12657-12658） ----
    static final int N = 30;
    static final double DELTA = 6_000.0;           // 初期粒子間隔 [m]
    static final double GAMMA_EOS = 19_000.0;      // 状態方程式の gamma [Pa]
    static final double SIN_PHI = 0.4;
    static final double H_TILDE = 0.8;
    static final double CUTOFF_H = 3.0;            // Gaussian打切り（仮定、MIZと共通）
    static final double WIND_K = 187.0;            // 式(33) k
    static final double WIND_KP = 20.0;            // 式(33) k'
    static final int PAIR_REBUILD = 20;
    /** 半解析解の外縁半径 [m]。初期正方形180km四方と等面積の円の半径。 */
    static final double R_MAX_SEMI = 180_000.0 / Math.sqrt(Math.PI);

    public static final class Snapshot {
        public final double time;
        public final double[] x, y, vx, vy, p;
        public final double dx;

        Snapshot(double time, IceParticle[] ps) {
            this.time = time;
            this.dx = DELTA;
            int n = ps.length;
            x = new double[n]; y = new double[n];
            vx = new double[n]; vy = new double[n]; p = new double[n];
            for (int i = 0; i < n; i++) {
                x[i] = ps[i].x.x; y[i] = ps[i].x.y;
                vx[i] = ps[i].v.x; vy[i] = ps[i].v.y; p[i] = ps[i].p;
            }
        }
    }

    public interface SnapshotListener {
        void onSnapshot(Snapshot snapshot);
    }

    public static final class Control {
        public final AtomicBoolean paused = new AtomicBoolean(false);
        public final AtomicBoolean stopped = new AtomicBoolean(false);
        public volatile double speed = 5.0; // 模擬日/実秒

        void waitIfPaused() {
            while (paused.get() && !stopped.get()) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    // ---- ケース設定 ----
    double etaMax = 1.0e11;
    double days = 60.0;
    double dt = 69.0;
    double windK = WIND_K;
    double windKp = WIND_KP;
    boolean densityMidpoint = false;
    double artificialViscosity = 0.0; // Monaghan型 alpha。0で無効（論文未記載）
    double xsph = 0.0; // XSPH速度平滑化 epsilon。0で無効（論文未記載）
    // delta-SPH密度拡散係数（論文未記載の安定化）。
    // delta=0 では論文の dt=69 s で33-48日に破綻するため、
    // 最小限の値として0.01を既定とする。--delta-sph 0 で無効化できる。
    double deltaSph = 0.01;
    double particleShift = 0.0; // 粒子シフト係数 D。0で無効（論文未記載）
    int densityReinitEvery = 0; // 密度再初期化の間隔[ステップ]。0で無効（論文未記載）

    // ---- 状態・結果 ----
    private IceParticle[] particles;
    private int[] pairI = new int[0];
    private int[] pairJ = new int[0];
    private double[] pairGradX = new double[0];
    private double[] pairGradY = new double[0];
    private double[] pairW = new double[0];
    private double[] concentration = new double[0];
    private double[] gradCX = new double[0];
    private double[] gradCY = new double[0];
    private int pairCount = 0;
    private SnapshotListener listener;
    private final Control control = new Control();

    boolean failed = false;
    String failReason = "";
    double finalTime = 0.0;
    int steps = 0;
    double maxRadius = Double.NaN;
    double meanRadius = Double.NaN;
    double maxSpeed = Double.NaN;
    double maxP = Double.NaN;
    double etaCapFraction = Double.NaN;
    double meanSigmaRatio = Double.NaN;
    double rmsVThetaNormBins = Double.NaN;
    double rmsPNormBins = Double.NaN;
    // 中心ビン（r < Delta）を除いたRMS。半解析解は中心近傍で
    // 符号条件 sgn[r d(v_theta/r)/dr]=+1 が崩れるため参考値として併記する。
    double rmsVThetaNormExclCenter = Double.NaN;
    double rmsPNormExclCenter = Double.NaN;

    // 半径ビン（幅 Delta、中心 3,9,...,105 km）
    static final int NBIN = 18;
    final double[] binCount = new double[NBIN];
    final double[] binVTheta = new double[NBIN];
    final double[] binVr = new double[NBIN];
    final double[] binP = new double[NBIN];
    final double[] binRho = new double[NBIN];

    public void setSnapshotListener(SnapshotListener listener) {
        this.listener = listener;
    }

    public Control getControl() {
        return control;
    }

    private double smoothingLength() {
        return H_TILDE * DELTA;
    }

    // ---- 渦風と半解析解（33)(36)-(38) ----

    /** 式(33)の周方向風速 [m/s]。時計回りで負。r は m。 */
    double windTheta(double r) {
        double rKm = r / 1000.0;
        return -windK * rKm / (rKm * rKm + windKp);
    }

    /** 半解析解の1点。r [m]、vTheta [m/s]、p [Pa]。 */
    record SemiPoint(double r, double vTheta, double p) {
    }

    /** 式(38): 圧力 P が与えられたときの周方向速度。符号は負側を選ぶ。 */
    double semiVTheta(double r, double p) {
        double rho = MizSph.RHO0;
        double h = MizSph.H_ICE;
        double a = rho * h * SIN_PHI / r;
        double b = MizSph.C_W * Math.sin(MizSph.BETA) * SIN_PHI
                + rho * h * MizSph.F_COR * SIN_PHI
                - MizSph.C_W * Math.cos(MizSph.BETA);
        double c = MizSph.C_A * windTheta(r)
                * (Math.cos(MizSph.ALPHA) - SIN_PHI * Math.sin(MizSph.ALPHA))
                + 2.0 * h * p * SIN_PHI / r;
        double disc = b * b - 4.0 * a * c;
        if (disc < 0.0) {
            return Double.NaN;
        }
        return (-b - Math.sqrt(disc)) / (2.0 * a);
    }

    /** 式(36)から得る dP/dr。 */
    private double semiDPdr(double r, double p) {
        double v = semiVTheta(r, p);
        double rho = MizSph.RHO0;
        double h = MizSph.H_ICE;
        return rho * MizSph.F_COR * v
                + (-MizSph.C_A * Math.sin(MizSph.ALPHA) * windTheta(r)
                + MizSph.C_W * Math.sin(MizSph.BETA) * v) / h
                + rho * v * v / r;
    }

    /**
     * 半解析解を \(r_{\max}\)（\(P=0\)）から内向きにRK4で積分する。
     * 論文どおり符号条件 \(\mathrm{sgn}[r\,d(v_\theta/r)/dr]=+1\) を仮定し、
     * 中心近傍の符号反転域は扱わない。
     */
    List<SemiPoint> semiAnalytical() {
        List<SemiPoint> out = new ArrayList<>();
        double r = R_MAX_SEMI;
        double p = 0.0;
        double dr = -100.0;
        while (r > 2_000.0) {
            double v = semiVTheta(r, p);
            if (!Double.isFinite(v) || !Double.isFinite(p)) {
                break;
            }
            out.add(new SemiPoint(r, v, p));
            double k1 = semiDPdr(r, p);
            double k2 = semiDPdr(r + dr / 2, p + dr * k1 / 2);
            double k3 = semiDPdr(r + dr / 2, p + dr * k2 / 2);
            double k4 = semiDPdr(r + dr, p + dr * k3);
            p += dr * (k1 + 2 * k2 + 2 * k3 + k4) / 6.0;
            r += dr;
        }
        return out;
    }

    private SemiPoint semiAt(List<SemiPoint> semi, double r) {
        SemiPoint best = null;
        for (SemiPoint s : semi) {
            if (best == null || Math.abs(s.r - r) < Math.abs(best.r - r)) {
                best = s;
            }
        }
        return best;
    }

    // ---- 初期化・近傍探索 ----

    private void buildParticles() {
        particles = new IceParticle[N * N];
        double h = smoothingLength();
        double volume = DELTA * DELTA;
        double mass = MizSph.RHO0 * volume;
        int idx = 0;
        for (int j = 0; j < N; j++) {
            for (int i = 0; i < N; i++) {
                IceParticle p = new IceParticle(
                        (i - (N - 1) / 2.0) * DELTA,
                        (j - (N - 1) / 2.0) * DELTA,
                        mass, volume, h, i, j);
                p.rho = MizSph.RHO0;
                particles[idx++] = p;
            }
        }
    }

    private void buildPairs() {
        double margin = 0.1 * DELTA;
        double searchRadius = CUTOFF_H * smoothingLength() + margin;
        double cell = searchRadius;
        Map<Long, List<Integer>> grid = new HashMap<>();
        for (int i = 0; i < particles.length; i++) {
            long key = cellKey((int) Math.floor(particles[i].x.x / cell),
                    (int) Math.floor(particles[i].x.y / cell));
            grid.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
        }
        List<int[]> pairs = new ArrayList<>();
        double r2max = searchRadius * searchRadius;
        for (int i = 0; i < particles.length; i++) {
            int cx = (int) Math.floor(particles[i].x.x / cell);
            int cy = (int) Math.floor(particles[i].x.y / cell);
            for (int gx = cx - 1; gx <= cx + 1; gx++) {
                for (int gy = cy - 1; gy <= cy + 1; gy++) {
                    List<Integer> bucket = grid.get(cellKey(gx, gy));
                    if (bucket == null) {
                        continue;
                    }
                    for (int j : bucket) {
                        if (j <= i) {
                            continue;
                        }
                        double dx = particles[i].x.x - particles[j].x.x;
                        double dy = particles[i].x.y - particles[j].x.y;
                        if (dx * dx + dy * dy <= r2max) {
                            pairs.add(new int[]{i, j});
                        }
                    }
                }
            }
        }
        pairCount = pairs.size();
        pairI = new int[pairCount];
        pairJ = new int[pairCount];
        pairGradX = new double[pairCount];
        pairGradY = new double[pairCount];
        pairW = new double[pairCount];
        for (int k = 0; k < pairCount; k++) {
            pairI[k] = pairs.get(k)[0];
            pairJ[k] = pairs.get(k)[1];
        }
    }

    private static long cellKey(int cx, int cy) {
        return ((long) cx << 32) | (cy & 0xffffffffL);
    }

    // ---- 力・ひずみ速度の評価（MizSphと共通の離散化） ----

    private void computeState() {
        computeStrainAndDensityRate();
        computeStressAndForce();
    }

    private void computeStrainAndDensityRate() {
        double h = smoothingLength();
        double cutoff = CUTOFF_H * h;
        double cutoff2 = cutoff * cutoff;
        SphKernel kernel = new GaussianKernel(h, CUTOFF_H);

        if (concentration.length != particles.length) {
            concentration = new double[particles.length];
            gradCX = new double[particles.length];
            gradCY = new double[particles.length];
        }
        double selfW = kernel.w(0.0);
        for (int i = 0; i < particles.length; i++) {
            IceParticle p = particles[i];
            p.epsXX = 0.0; p.epsYY = 0.0; p.epsXY = 0.0;
            p.drhoDt = 0.0;
            p.a.set(0.0, 0.0);
            concentration[i] = (p.m / p.rho) * selfW;
            gradCX[i] = 0.0;
            gradCY[i] = 0.0;
        }

        // 第1パス: ひずみ速度（23）と密度変化率（17）。
        // カーネル勾配は第2パスで再利用するため保存する。
        for (int k = 0; k < pairCount; k++) {
            IceParticle pi = particles[pairI[k]];
            IceParticle pj = particles[pairJ[k]];
            double dx = pi.x.x - pj.x.x;
            double dy = pi.x.y - pj.x.y;
            double r2 = dx * dx + dy * dy;
            if (r2 > cutoff2 || r2 == 0.0) {
                pairGradX[k] = 0.0;
                pairGradY[k] = 0.0;
                pairW[k] = 0.0;
                continue;
            }
            double r = Math.sqrt(r2);
            double w = kernel.w(r);
            pairW[k] = w;
            double dWdx = kernel.gradX(dx, r);
            double dWdy = kernel.gradY(dy, r);
            pairGradX[k] = dWdx;
            pairGradY[k] = dWdy;
            double du = pj.v.x - pi.v.x;
            double dv = pj.v.y - pi.v.y;
            double fi = pj.m / pj.rho;
            double fj = pi.m / pi.rho;
            pi.epsXX += fi * du * dWdx;
            pi.epsYY += fi * dv * dWdy;
            pi.epsXY += 0.5 * fi * (dv * dWdx + du * dWdy);
            pj.epsXX += fj * du * dWdx;
            pj.epsYY += fj * dv * dWdy;
            pj.epsXY += 0.5 * fj * (dv * dWdx + du * dWdy);
            double s = -du * dWdx - dv * dWdy;
            pi.drhoDt += pi.rho * fi * s;
            pj.drhoDt += pj.rho * fj * s;
            concentration[pairI[k]] += fi * w;
            concentration[pairJ[k]] += fj * w;
            gradCX[pairI[k]] += fi * dWdx;
            gradCY[pairI[k]] += fi * dWdy;
            gradCX[pairJ[k]] -= fj * dWdx;
            gradCY[pairJ[k]] -= fj * dWdy;
            if (deltaSph > 0.0) {
                // Molteni & Colagrossi (2009) の密度拡散項。
                // (x_j-x_i)・grad_i W = -dx・gradW > 0 を使う。
                double c0 = soundSpeed(MizSph.RHO0);
                double factor = deltaSph * h * c0
                        * (-dx * dWdx - dy * dWdy) / (r2 + 0.01 * h * h);
                double drho = 2.0 * (pj.rho - pi.rho);
                pi.drhoDt += factor * fi * drho;
                pj.drhoDt -= factor * fj * drho;
            }
        }

    }

    private void computeStressAndForce() {
        for (IceParticle p : particles) {
            p.p = MizSph.pressure(p.rho, GAMMA_EOS);
            double diff = Math.sqrt(
                    (p.epsXX - p.epsYY) * (p.epsXX - p.epsYY)
                            + 4.0 * p.epsXY * p.epsXY);
            p.eta = MizSph.viscosity(p.p, diff, SIN_PHI, etaMax);
            p.sigmaXX = p.p - p.eta * (p.epsXX - p.epsYY);
            p.sigmaYY = p.p + p.eta * (p.epsXX - p.epsYY);
            p.sigmaXY = -2.0 * p.eta * p.epsXY;
        }

        // 第2パス: 応力発散（21)(22）の対称形
        for (int k = 0; k < pairCount; k++) {
            double dWdx = pairGradX[k];
            double dWdy = pairGradY[k];
            if (dWdx == 0.0 && dWdy == 0.0) {
                continue;
            }
            IceParticle pi = particles[pairI[k]];
            IceParticle pj = particles[pairJ[k]];
            double rhoI2 = pi.rho * pi.rho;
            double rhoJ2 = pj.rho * pj.rho;
            double cXX = pi.sigmaXX / rhoI2 + pj.sigmaXX / rhoJ2;
            double cYY = pi.sigmaYY / rhoI2 + pj.sigmaYY / rhoJ2;
            double cXY = pi.sigmaXY / rhoI2 + pj.sigmaXY / rhoJ2;
            double ax = cXX * dWdx + cXY * dWdy;
            double ay = cXY * dWdx + cYY * dWdy;
            pi.a.x -= pj.m * ax;
            pi.a.y -= pj.m * ay;
            pj.a.x += pi.m * ax;
            pj.a.y += pi.m * ay;
            if (artificialViscosity > 0.0) {
                double dx = pi.x.x - pj.x.x;
                double dy = pi.x.y - pj.x.y;
                double dvx = pi.v.x - pj.v.x;
                double dvy = pi.v.y - pj.v.y;
                double vr = dvx * dx + dvy * dy;
                if (vr < 0.0) {
                    double h = smoothingLength();
                    double mu = h * vr / (dx * dx + dy * dy + 0.01 * h * h);
                    double ci = soundSpeed(pi.rho);
                    double cj = soundSpeed(pj.rho);
                    double cBar = 0.5 * (ci + cj);
                    double rhoBar = 0.5 * (pi.rho + pj.rho);
                    double alpha = artificialViscosity;
                    double beta = 2.0 * alpha;
                    double piIj = (-alpha * cBar * mu + beta * mu * mu) / rhoBar;
                    pi.a.x -= pj.m * piIj * dWdx;
                    pi.a.y -= pj.m * piIj * dWdy;
                    pj.a.x += pi.m * piIj * dWdx;
                    pj.a.y += pi.m * piIj * dWdy;
                }
            }
        }

        // 外力: コリオリ、渦風応力、水応力（式(1)-(3)(33)）
        for (IceParticle p : particles) {
            double r = Math.hypot(p.x.x, p.x.y);
            double windX = 0.0;
            double windY = 0.0;
            if (r > 0.0) {
                double vTheta = windTheta(r);
                // theta方向単位ベクトル (-y/r, x/r)
                windX = vTheta * (-p.x.y / r);
                windY = vTheta * (p.x.x / r);
            }
            double tauAx = MizSph.C_A * (Math.cos(MizSph.ALPHA) * windX
                    - Math.sin(MizSph.ALPHA) * windY);
            double tauAy = MizSph.C_A * (Math.sin(MizSph.ALPHA) * windX
                    + Math.cos(MizSph.ALPHA) * windY);
            double denom = p.rho * MizSph.H_ICE;
            p.a.x += MizSph.F_COR * p.v.y + tauAx / denom
                    - MizSph.C_W * (Math.cos(MizSph.BETA) * p.v.x
                    - Math.sin(MizSph.BETA) * p.v.y) / denom;
            p.a.y += -MizSph.F_COR * p.v.x + tauAy / denom
                    - MizSph.C_W * (Math.sin(MizSph.BETA) * p.v.x
                    + Math.cos(MizSph.BETA) * p.v.y) / denom;
        }
    }

    /** 状態方程式（26）から得る音速 sqrt(dP/drho)。人工粘性用。 */
    private static double soundSpeed(double rho) {
        double denom = MizSph.RHO_MAX - rho;
        return Math.sqrt(GAMMA_EOS * (MizSph.RHO_MAX - MizSph.RHO0)
                / (denom * denom));
    }

    // ---- 時間発展 ----

    @Override
    public void run() {
        try {
            runCase();
        } catch (RuntimeException e) {
            failed = true;
            failReason = String.valueOf(e);
        }
    }

    void runCase() {
        buildParticles();
        buildPairs();
        computeState();

        double totalTime = days * 86400.0;
        int nSteps = (int) Math.round(totalTime / dt);
        double sampleStart = Math.max(0.0, totalTime - 5.0 * 86400.0);
        int sampleEvery = Math.max(1, (int) Math.round(86400.0 / dt)); // 1日ごと
        long startNanos = System.nanoTime();
        publish(0.0);

        for (int step = 1; step <= nSteps; step++) {
            if (control.stopped.get()) {
                break;
            }
            control.waitIfPaused();
            double[] corrX = null;
            double[] corrY = null;
            if (xsph > 0.0) {
                corrX = new double[particles.length];
                corrY = new double[particles.length];
                for (int k = 0; k < pairCount; k++) {
                    if (pairW[k] == 0.0) {
                        continue;
                    }
                    IceParticle pi = particles[pairI[k]];
                    IceParticle pj = particles[pairJ[k]];
                    double fi = pj.m / pj.rho * pairW[k];
                    double fj = pi.m / pi.rho * pairW[k];
                    corrX[pairI[k]] += fi * (pj.v.x - pi.v.x);
                    corrY[pairI[k]] += fi * (pj.v.y - pi.v.y);
                    corrX[pairJ[k]] += fj * (pi.v.x - pj.v.x);
                    corrY[pairJ[k]] += fj * (pi.v.y - pj.v.y);
                }
            }
            for (int i = 0; i < particles.length; i++) {
                IceParticle p = particles[i];
                double vx = p.v.x + (corrX != null ? xsph * corrX[i] : 0.0);
                double vy = p.v.y + (corrY != null ? xsph * corrY[i] : 0.0);
                p.x.x += dt * vx + 0.5 * dt * dt * p.a.x;
                p.x.y += dt * vy + 0.5 * dt * dt * p.a.y;
                p.v.x += 0.5 * dt * p.a.x;
                p.v.y += 0.5 * dt * p.a.y;
                if (!densityMidpoint) {
                    p.rho += dt * p.drhoDt;
                }
            }
            if (particleShift > 0.0) {
                applyParticleShift();
            }
            if (densityReinitEvery > 0 && step % densityReinitEvery == 0) {
                reinitializeDensity();
            }
            if (step % PAIR_REBUILD == 0) {
                buildPairs();
            }
            if (densityMidpoint) {
                // 密度変化率を新しい位置・半ステップ速度で評価してから
                // 密度を更新し、その密度で応力・力を評価する（中点型）。
                computeStrainAndDensityRate();
                for (IceParticle p : particles) {
                    p.rho += dt * p.drhoDt;
                }
                computeStressAndForce();
            } else {
                computeState();
            }
            for (IceParticle p : particles) {
                p.v.x += 0.5 * dt * p.a.x;
                p.v.y += 0.5 * dt * p.a.y;
            }
            double time = step * dt;
            steps = step;
            finalTime = time;
            if (!checkFinite(step)) {
                return;
            }
            if (time >= sampleStart && step % sampleEvery == 0) {
                accumulateBins();
            }
            if (listener != null && step % 500 == 0) {
                publish(time);
                pace(time, startNanos);
            }
        }
        publish(finalTime);
        finishStats();
    }

    /**
     * 粒子シフト（Xu et al. 2009 型）: 濃度勾配と逆向きに内部粒子を
     * 少し動かして配置を正則化する。自由表面粒子（濃度 &lt; 0.9）は動かさない。
     */
    private void applyParticleShift() {
        double h = smoothingLength();
        double maxShift = 0.1 * DELTA;
        for (int i = 0; i < particles.length; i++) {
            if (concentration[i] < 0.9) {
                continue;
            }
            double shiftX = -particleShift * h * h * gradCX[i];
            double shiftY = -particleShift * h * h * gradCY[i];
            double norm = Math.hypot(shiftX, shiftY);
            if (norm > maxShift) {
                shiftX *= maxShift / norm;
                shiftY *= maxShift / norm;
            }
            particles[i].x.x += shiftX;
            particles[i].x.y += shiftY;
        }
    }

    /**
     * 密度のShepard再初期化: rho_i = sum m_j W_ij / sum V_j W_ij。
     * 定数密度を保ち、粒子スケールの密度変動を取り除く。
     */
    private void reinitializeDensity() {
        double h = smoothingLength();
        double selfW = 1.0 / (Math.PI * h * h);
        double[] numerator = new double[particles.length];
        double[] denominator = new double[particles.length];
        for (int i = 0; i < particles.length; i++) {
            numerator[i] = particles[i].m * selfW;
            denominator[i] = (particles[i].m / particles[i].rho) * selfW;
        }
        for (int k = 0; k < pairCount; k++) {
            if (pairW[k] == 0.0) {
                continue;
            }
            IceParticle pi = particles[pairI[k]];
            IceParticle pj = particles[pairJ[k]];
            numerator[pairI[k]] += pj.m * pairW[k];
            denominator[pairI[k]] += (pj.m / pj.rho) * pairW[k];
            numerator[pairJ[k]] += pi.m * pairW[k];
            denominator[pairJ[k]] += (pi.m / pi.rho) * pairW[k];
        }
        for (int i = 0; i < particles.length; i++) {
            if (denominator[i] > 0.0) {
                particles[i].rho = numerator[i] / denominator[i];
            }
        }
    }

    private boolean checkFinite(int step) {
        for (IceParticle p : particles) {
            if (!Double.isFinite(p.x.x) || !Double.isFinite(p.x.y)
                    || !Double.isFinite(p.v.x) || !Double.isFinite(p.v.y)
                    || !Double.isFinite(p.rho)) {
                failed = true;
                failReason = "non-finite state at step " + step;
                return false;
            }
            if (p.rho < 0.5 * MizSph.RHO0 || p.rho > 0.995 * MizSph.RHO_MAX) {
                failed = true;
                failReason = String.format(Locale.ROOT,
                        "density out of range rho=%.1f at step %d", p.rho, step);
                return false;
            }
        }
        return true;
    }

    private void accumulateBins() {
        for (IceParticle p : particles) {
            double r = Math.hypot(p.x.x, p.x.y);
            int bin = (int) (r / DELTA);
            if (bin < 0 || bin >= NBIN) {
                continue;
            }
            double vr = r > 0 ? (p.x.x * p.v.x + p.x.y * p.v.y) / r : 0.0;
            double vTheta = r > 0 ? (-p.x.y * p.v.x + p.x.x * p.v.y) / r : 0.0;
            binCount[bin]++;
            binVTheta[bin] += vTheta;
            binVr[bin] += vr;
            binP[bin] += p.p;
            binRho[bin] += p.rho;
        }
    }

    private void finishStats() {
        maxRadius = 0.0;
        meanRadius = 0.0;
        maxSpeed = 0.0;
        maxP = 0.0;
        int capCount = 0;
        int pressCount = 0;
        double ratioSum = 0.0;
        int ratioCount = 0;
        for (IceParticle p : particles) {
            double r = Math.hypot(p.x.x, p.x.y);
            maxRadius = Math.max(maxRadius, r);
            meanRadius += r;
            maxSpeed = Math.max(maxSpeed, Math.hypot(p.v.x, p.v.y));
            maxP = Math.max(maxP, p.p);
            if (p.p > 0.0) {
                pressCount++;
                if (p.eta >= etaMax * (1.0 - 1e-12)) {
                    capCount++;
                }
            }
            if (p.p > 100.0) {
                // 偏差応力の大きさ / (P sin phi)。降伏状態で1。
                double dev = Math.sqrt(
                        Math.pow((p.sigmaXX - p.sigmaYY) / 2.0, 2)
                                + p.sigmaXY * p.sigmaXY);
                ratioSum += dev / (p.p * SIN_PHI);
                ratioCount++;
            }
        }
        meanRadius /= particles.length;
        etaCapFraction = pressCount > 0 ? (double) capCount / pressCount : 0.0;
        meanSigmaRatio = ratioCount > 0 ? ratioSum / ratioCount : Double.NaN;

        List<SemiPoint> semi = semiAnalytical();
        double sv = 0.0;
        double sp = 0.0;
        int nb = 0;
        double svEx = 0.0;
        double spEx = 0.0;
        int nbEx = 0;
        for (int bin = 0; bin < NBIN; bin++) {
            if (binCount[bin] < 10) {
                continue;
            }
            double rCenter = (bin + 0.5) * DELTA;
            if (rCenter > R_MAX_SEMI) {
                continue;
            }
            SemiPoint s = semiAt(semi, rCenter);
            double dv = (binVTheta[bin] / binCount[bin] - s.vTheta)
                    / (DELTA * MizSph.F_COR);
            double dp = (binP[bin] / binCount[bin] - s.p)
                    / (DELTA * DELTA * MizSph.F_COR * MizSph.F_COR * MizSph.RHO0);
            sv += dv * dv;
            sp += dp * dp;
            nb++;
            if (bin >= 1) {
                svEx += dv * dv;
                spEx += dp * dp;
                nbEx++;
            }
        }
        if (nb > 0) {
            rmsVThetaNormBins = Math.sqrt(sv / nb);
            rmsPNormBins = Math.sqrt(sp / nb);
        }
        if (nbEx > 0) {
            rmsVThetaNormExclCenter = Math.sqrt(svEx / nbEx);
            rmsPNormExclCenter = Math.sqrt(spEx / nbEx);
        }
    }

    private void publish(double time) {
        if (listener != null) {
            listener.onSnapshot(new Snapshot(time, particles));
        }
    }

    private void pace(double simTime, long startNanos) {
        double speed = control.speed; // 模擬日/実秒
        if (speed <= 0.0) {
            return;
        }
        double targetReal = (simTime / 86400.0) / speed;
        double elapsed = (System.nanoTime() - startNanos) / 1.0e9;
        double sleep = targetReal - elapsed;
        if (sleep > 0.001) {
            try {
                Thread.sleep((long) (sleep * 1000.0));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ---- 出力 ----

    String caseName() {
        String eta = etaMax == 1.0e10 ? "1e10"
                : etaMax == 3.0e10 ? "3e10"
                : etaMax == 1.0e11 ? "1e11"
                : String.format(Locale.ROOT, "%.3g", etaMax);
        String wind = (windK == WIND_K && windKp == WIND_KP) ? ""
                : String.format(Locale.ROOT, "_k%.0f_kp%.0f", windK, windKp);
        String stab = "";
        if (deltaSph > 0.0) {
            stab += String.format(Locale.ROOT, "_dsph%g", deltaSph);
        }
        if (particleShift > 0.0) {
            stab += String.format(Locale.ROOT, "_shift%g", particleShift);
        }
        if (densityReinitEvery > 0) {
            stab += "_reinit" + densityReinitEvery;
        }
        if (artificialViscosity > 0.0) {
            stab += String.format(Locale.ROOT, "_av%g", artificialViscosity);
        }
        if (xsph > 0.0) {
            stab += String.format(Locale.ROOT, "_xsph%g", xsph);
        }
        return "vortex_eta" + eta + wind + stab;
    }

    void writeRadialProfile(Path out) throws IOException {
        List<SemiPoint> semi = semiAnalytical();
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            CsvMeta.write(w, "solver", "miz-vortex");
            CsvMeta.write(w, "case", caseName());
            w.write("bin,r_center_km,count,vtheta_mean_mps,vr_mean_mps,p_mean_pa,"
                    + "rho_mean_kgm3,vtheta_semi_mps,p_semi_pa,"
                    + "minus_vtheta_norm,p_norm,minus_vtheta_semi_norm,p_semi_norm\n");
            for (int bin = 0; bin < NBIN; bin++) {
                double rCenter = (bin + 0.5) * DELTA;
                SemiPoint s = semiAt(semi, rCenter);
                double n = Math.max(1.0, binCount[bin]);
                double vTheta = binVTheta[bin] / n;
                double pMean = binP[bin] / n;
                w.write(String.format(Locale.ROOT,
                        "%d,%.1f,%.0f,%.6f,%.6f,%.2f,%.3f,%.6f,%.2f,"
                                + "%.6f,%.6f,%.6f,%.6f%n",
                        bin, rCenter / 1000.0, binCount[bin], vTheta,
                        binVr[bin] / n, pMean, binRho[bin] / n,
                        s.vTheta, s.p,
                        -vTheta / (DELTA * MizSph.F_COR),
                        pMean / (DELTA * DELTA * MizSph.F_COR * MizSph.F_COR
                                * MizSph.RHO0),
                        -s.vTheta / (DELTA * MizSph.F_COR),
                        s.p / (DELTA * DELTA * MizSph.F_COR * MizSph.F_COR
                                * MizSph.RHO0)));
            }
        }
    }

    void writeParticles(Path out) throws IOException {
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            CsvMeta.write(w, "solver", "miz-vortex");
            CsvMeta.write(w, "case", caseName());
            w.write("x_km,y_km,vx_mps,vy_mps,r_km,vtheta_mps,vr_mps,p_pa,rho_kgm3,eta_pa_s\n");
            for (IceParticle p : particles) {
                double r = Math.hypot(p.x.x, p.x.y);
                double vr = r > 0 ? (p.x.x * p.v.x + p.x.y * p.v.y) / r : 0.0;
                double vTheta = r > 0
                        ? (-p.x.y * p.v.x + p.x.x * p.v.y) / r : 0.0;
                w.write(String.format(Locale.ROOT,
                        "%.4f,%.4f,%.6f,%.6f,%.4f,%.6f,%.6f,%.2f,%.3f,%.6g%n",
                        p.x.x / 1000.0, p.x.y / 1000.0, p.v.x, p.v.y,
                        r / 1000.0, vTheta, vr, p.p, p.rho, p.eta));
            }
        }
    }

    void writeSemiAnalytical(Path out) throws IOException {
        List<SemiPoint> semi = semiAnalytical();
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            CsvMeta.write(w, "solver", "miz-vortex");
            w.write("r_km,vtheta_mps,p_pa,minus_vtheta_norm,p_norm,wind_theta_mps\n");
            for (SemiPoint s : semi) {
                if (Math.round(s.r) % 1000 != 0) {
                    continue;
                }
                w.write(String.format(Locale.ROOT,
                        "%.3f,%.6f,%.2f,%.6f,%.6f,%.4f%n",
                        s.r / 1000.0, s.vTheta, s.p,
                        -s.vTheta / (DELTA * MizSph.F_COR),
                        s.p / (DELTA * DELTA * MizSph.F_COR * MizSph.F_COR
                                * MizSph.RHO0),
                        windTheta(s.r)));
            }
        }
    }

    String summaryLine() {
        return String.format(Locale.ROOT,
                "%s status=%s t=%.1fd steps=%d maxRadius=%.1fkm meanRadius=%.1fkm "
                        + "maxSpeed=%.4f maxP=%.0fPa etaCapFrac=%.3f "
                        + "devStress/(Psinphi)=%.3f rmsVThetaNormBins=%.4f "
                        + "rmsPNormBins=%.3f rmsVExclCenter=%.4f "
                        + "rmsPExclCenter=%.3f %s",
                caseName(), failed ? "FAILED" : "ok", finalTime / 86400.0, steps,
                maxRadius / 1000.0, meanRadius / 1000.0, maxSpeed, maxP,
                etaCapFraction, meanSigmaRatio, rmsVThetaNormBins, rmsPNormBins,
                rmsVThetaNormExclCenter, rmsPNormExclCenter,
                failed ? failReason : "");
    }

    // ---- 自己テスト ----

    private static void selfTest() {
        VortexSph v = new VortexSph();
        // 式(33): 最大風速は r=sqrt(k')=4.47 km で 20.9 m/s
        double rPeak = Math.sqrt(WIND_KP) * 1000.0;
        check("wind peak speed", -v.windTheta(rPeak), 20.91, 0.05);
        check("wind at 100km", -v.windTheta(100_000.0), 1.866, 0.01);
        // 半解析解: Fig.11の実線に対応する値
        List<SemiPoint> semi = v.semiAnalytical();
        double maxMinusV = semi.stream().mapToDouble(s -> -s.vTheta).max().orElse(0);
        double maxP = semi.stream().mapToDouble(s -> s.p).max().orElse(0);
        check("semi max -v_theta", maxMinusV, 0.2349, 0.005);
        check("semi max -v_theta/(Delta f)", maxMinusV / (DELTA * MizSph.F_COR),
                0.2719, 0.01);
        check("semi max P", maxP, 672.0, 20.0);
        SemiPoint at60 = v.semiAt(semi, 60_000.0);
        check("semi -v_theta/(Delta f) at 60km",
                -at60.vTheta / (DELTA * MizSph.F_COR), 0.0677, 0.005);
        check("semi P norm at 60km",
                at60.p / (DELTA * DELTA * MizSph.F_COR * MizSph.F_COR * MizSph.RHO0),
                0.413, 0.03);
        System.out.println("SELF-TEST OK");
    }

    private static void check(String name, double actual, double expected, double tol) {
        if (Math.abs(actual - expected) > tol) {
            throw new AssertionError(name + ": actual=" + actual
                    + " expected=" + expected);
        }
        System.out.printf(Locale.ROOT, "PASS %s = %.6g%n", name, actual);
    }

    // ---- main ----

    public static void main(String[] args) throws IOException {
        VortexSph solver = new VortexSph();
        Path outDir = Path.of("results/vortex");
        boolean sweep = false;
        boolean live = true; // LiveViewerを既定で表示する
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--self-test" -> {
                    selfTest();
                    return;
                }
                case "--sweep" -> sweep = true;
                case "--live" -> live = true;
                case "--no-live" -> live = false;
                case "--eta-max" -> solver.etaMax = Double.parseDouble(args[++i]);
                case "--days" -> solver.days = Double.parseDouble(args[++i]);
                case "--dt" -> solver.dt = Double.parseDouble(args[++i]);
                case "--wind-k" -> solver.windK = Double.parseDouble(args[++i]);
                case "--wind-kp" -> solver.windKp = Double.parseDouble(args[++i]);
                case "--density-midpoint" -> solver.densityMidpoint = true;
                case "--artificial-viscosity" ->
                        solver.artificialViscosity = Double.parseDouble(args[++i]);
                case "--xsph" -> solver.xsph = Double.parseDouble(args[++i]);
                case "--delta-sph" -> solver.deltaSph = Double.parseDouble(args[++i]);
                case "--particle-shift" ->
                        solver.particleShift = Double.parseDouble(args[++i]);
                case "--density-reinit-every" ->
                        solver.densityReinitEvery = Integer.parseInt(args[++i]);
                case "--out-dir" -> outDir = Path.of(args[++i]);
                default -> throw new IllegalArgumentException("unknown option: " + args[i]);
            }
        }
        Files.createDirectories(outDir);
        if (live && !sweep && GraphicsEnvironment.isHeadless()) {
            System.err.println("画面を表示できない環境のため、LiveViewerなしで計算します。");
            live = false;
        }
        if (live && !sweep) {
            VortexLiveViewer.start(solver);
            return;
        }
        List<VortexSph> cases = new ArrayList<>();
        if (sweep) {
            for (double eta : new double[]{1.0e10, 3.0e10, 1.0e11}) {
                VortexSph c = new VortexSph();
                c.etaMax = eta;
                c.days = solver.days;
                c.dt = solver.dt;
                c.artificialViscosity = solver.artificialViscosity;
                c.densityMidpoint = solver.densityMidpoint;
                c.xsph = solver.xsph;
                c.deltaSph = solver.deltaSph;
                c.particleShift = solver.particleShift;
                c.densityReinitEvery = solver.densityReinitEvery;
                cases.add(c);
            }
        } else {
            cases.add(solver);
        }
        // 半解析解は風速パラメータごとに1回書く
        solver.writeSemiAnalytical(outDir.resolve("semianalytical.csv"));
        Path summary = outDir.resolve("summary.csv");
        try (BufferedWriter w = Files.newBufferedWriter(summary, StandardCharsets.UTF_8)) {
            CsvMeta.write(w, "solver", "miz-vortex");
            w.write("case,eta_max,wind_k,wind_kp,status,max_radius_km,mean_radius_km,"
                    + "max_speed_mps,max_p_pa,eta_cap_fraction,dev_stress_ratio,"
                    + "rms_vtheta_norm_bins,rms_p_norm_bins,"
                    + "rms_vtheta_excl_center,rms_p_excl_center,runtime_s\n");
            for (VortexSph c : cases) {
                long t0 = System.nanoTime();
                c.runCase();
                double runtime = (System.nanoTime() - t0) / 1.0e9;
                System.out.println(c.summaryLine()
                        + String.format(Locale.ROOT, " runtime=%.1fs", runtime));
                c.writeRadialProfile(outDir.resolve("radial_" + c.caseName() + ".csv"));
                c.writeParticles(outDir.resolve("particles_" + c.caseName() + ".csv"));
                w.write(String.format(Locale.ROOT,
                        "%s,%.3g,%.0f,%.0f,%s,%.3f,%.3f,%.6f,%.2f,%.4f,%.4f,"
                                + "%.6f,%.6f,%.6f,%.6f,%.2f%n",
                        c.caseName(), c.etaMax, c.windK, c.windKp,
                        c.failed ? "FAILED" : "ok", c.maxRadius / 1000.0,
                        c.meanRadius / 1000.0, c.maxSpeed, c.maxP,
                        c.etaCapFraction, c.meanSigmaRatio,
                        c.rmsVThetaNormBins, c.rmsPNormBins,
                        c.rmsVThetaNormExclCenter, c.rmsPNormExclCenter,
                        runtime));
                w.flush();
            }
        }
        System.out.println("summary: " + summary);
    }
}
