package sph.miz;

import numviz.NvColorScale;

import java.awt.Color;
import java.util.Locale;
import numviz.NvPainter;
import numviz.NvLiveControl;
import numviz.NvLiveWindow;

/**
 * 計算と並列に描画するリアルタイム表示の入口。
 *
 * <p>描画骨格はNumVizの {@link NvLiveWindow}、色変換は
 * {@link NvColorScale} が担う。本クラスはスナップショット固有の
 * Painterと、ソルバー制御への接続だけを持つ。</p>
 */
public final class VortexLiveViewer {

    private VortexLiveViewer() {
    }


    private static final int WIDTH = 760;
    private static final int HEIGHT = 760;
    private static final double VIEW = 115_000.0;

    /** NumViz の NvPainter を継承した描画本体。 */
    static final class Painter extends NvPainter<VortexSph.Snapshot> {
        Painter() {
            super(WIDTH, HEIGHT, null, NvColorScale.defaultColorMap());
        }

        void setSnapshot(VortexSph.Snapshot snapshot) {
            this.object = snapshot;
        }

        @Override
        public void render() {
            clear(g2);
            scale = Math.min(width, height) / (2.0 * VIEW);
            xOffset = width / 2;
            yOffset = height / 2;

            VortexSph.Snapshot snapshot = object;
            if (snapshot == null) {
                g2.setColor(colorMap.getBlack());
                g2.drawString("計算開始待ち", 12, 20);
                return;
            }
            double pMax = 1.0;
            for (double p : snapshot.p) {
                pMax = Math.max(pMax, p);
            }
            int size = Math.max(3, (int) Math.round(snapshot.dx * 0.8 * scale));
            for (int i = 0; i < snapshot.x.length; i++) {
                int[] c = getXY(snapshot.x[i], snapshot.y[i]);
                g2.setColor(NvColorScale.color(colorMap, snapshot.p[i],
                        0.0, pMax));
                g2.fillOval(c[0] - size / 2, c[1] - size / 2, size, size);
            }
            g2.setColor(colorMap.getBlack());
            g2.drawString(String.format(Locale.ROOT,
                    "t = %.1f 日  Pmax = %.0f Pa",
                    snapshot.time / 86400.0, pMax), 12, 20);
            g2.drawString("pressure: 0", 12, height - 28);
            g2.drawString(String.format(Locale.ROOT, "%.0f Pa", pMax),
                    12, height - 12);
            NvColorScale.drawColorBar(g2, colorMap, 110, height - 24, 200, 12);
        }
    }

    /** ヘッドレス検証用。スナップショットを PNG へ描画する。 */
    public static void renderSnapshotPng(VortexSph.Snapshot snapshot,
                                         String path) {
        Painter painter = new Painter();
        painter.setSnapshot(snapshot);
        painter.render();
        painter.swap();
        painter.saveImageAsPng(path);
    }

    /**
     * ウィンドウを開き、計算スレッドを開始する。
     * 描画骨格はNumVizの {@link NvLiveWindow} が担う。
     * 計算終了後もウィンドウは開いたままになる。
     */
    public static void start(VortexSph solver) {
        VortexSph.Control control = solver.getControl();
        NvLiveWindow<VortexSph.Snapshot> window = new NvLiveWindow<>(
                "渦SPH リアルタイム表示 (NumViz)",
                new Painter(),
                new NvLiveControl() {
                    @Override
                    public void pause() {
                        control.paused.set(true);
                    }

                    @Override
                    public void resume() {
                        control.paused.set(false);
                    }

                    @Override
                    public void stop() {
                        control.stopped.set(true);
                    }

                    @Override
                    public void setSpeed(double speed) {
                        control.speed = speed == 0.0 ? 0.0 : 5.0 * speed;
                    }
                },
                snapshot -> String.format(Locale.ROOT, "t = %.1f 日", snapshot.time / 86400.0),
                true);
        solver.setSnapshotListener(window::publish);
        window.showWindow();
        new Thread(solver, "calculation").start();
    }
}
