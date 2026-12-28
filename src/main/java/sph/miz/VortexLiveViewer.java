package sph.miz;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import numviz.NvPainter;
import numviz.NvPanel;

/**
 * 渦SPH計算と並列に描画するリアルタイムビューワー（NumViz利用版）。
 * 粒子は圧力で色分けする（0から当該スナップショットの最大圧力）。
 *
 * 描画本体は NumViz の {@link NvPainter}（二重 BufferedImage への
 * 描画、{@code render()}＋{@code swap()}）と {@link NvPanel}（表示）に
 * 置き換えた。色は {@code NvColorScale.defaultColorMap()}（既定は本人の指定による
 * BlueGreenRedColorMap256（青→シアン→緑→黄→赤）。色表の選択肢は
 * NvColorScale.defaultColorMap() を参照）を使い、値から添字への
 * 変換は {@link NvColorScale} が担う（NumViz に値→色の API は無い）。
 * 粒子・壁・輪郭・カラーバー・文字の描画手順自体は NumViz に部品が
 * 無いため、Painter の {@code render()} 内で {@code g2} に対して
 * 従来どおり行う。座標変換は NvPainter の {@code scale} /
 * {@code xOffset} / {@code yOffset} と {@code getXY()} を使う。
 *
 * <p>NumViz に無い部分は配線側で補う。NvPanel は再描画要求を出さない
 * ため描画スレッドが render＋swap の後に EDT へ repaint を依頼し、
 * NvFrame が無いため JFrame と操作部は本クラスで作る。
 * 計算スレッドは不変スナップショットを {@link AtomicReference} に
 * 置くだけで描画を待たず、描画は最新スナップショットのみ読む。</p>
 */
public class VortexLiveViewer extends JPanel implements Runnable {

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

    private final AtomicReference<VortexSph.Snapshot> latest = new AtomicReference<>();
    private volatile boolean drawing = true;
    private volatile VortexSph.Snapshot drawn;
    private final Painter painter = new Painter();
    private final NvPanel<VortexSph.Snapshot> panel = new NvPanel<>(painter);
    private JLabel statusLabel;

    public VortexLiveViewer() {
        setLayout(new BorderLayout());
        add(panel, BorderLayout.CENTER);
    }

    /** 計算スレッドから呼ばれる。参照を差し替えるだけなので計算を止めない。 */
    public void publish(VortexSph.Snapshot snapshot) {
        latest.set(snapshot);
    }

    public void stopDrawing() {
        drawing = false;
    }

    void setStatusLabel(JLabel label) {
        this.statusLabel = label;
    }

    /**
     * 描画スレッドの本体。新しいスナップショットがあれば NumViz の
     * Painter へ描画し（render＋swap）、EDT に再描画を頼む。
     * NvPanel 自身は再描画要求を出さないため、この依頼は配線側の補いである。
     */
    @Override
    public void run() {
        while (drawing) {
            VortexSph.Snapshot snapshot = latest.get();
            if (snapshot != null && snapshot != drawn) {
                drawn = snapshot;
                painter.setSnapshot(snapshot);
                painter.render();
                painter.swap();
                SwingUtilities.invokeLater(() -> {
                    panel.repaint();
                    if (statusLabel != null) {
                        statusLabel.setText(String.format(Locale.ROOT, "t = %.1f 日", snapshot.time / 86400.0));
                    }
                });
            }
            try {
                Thread.sleep(33); // 約30 fps
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** ヘッドレス検証用。スナップショットを PNG へ描画する。 */
    public static void renderSnapshotPng(VortexSph.Snapshot snapshot, String path) {
        Painter painter = new Painter();
        painter.setSnapshot(snapshot);
        painter.render();
        painter.swap();
        painter.saveImageAsPng(path);
    }

    /**
     * ウィンドウを開き、計算スレッドと描画スレッドを開始する。
     * NvFrame は NumViz に無いため JFrame はここで作る（NumViz 外の補い）。
     */
    public static void start(VortexSph solver) {
        VortexLiveViewer viewer = new VortexLiveViewer();
        VortexSph.Control control = solver.getControl();
        solver.setSnapshotListener(viewer::publish);

        Thread drawThread = new Thread(viewer, "drawing");
        Thread calcThread = new Thread(solver, "calculation");

        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("渦SPH リアルタイム表示 (NumViz)");
            frame.setLayout(new BorderLayout());
            frame.add(viewer, BorderLayout.CENTER);

            JLabel status = new JLabel("t = 0.0 日");
            viewer.setStatusLabel(status);

            JButton pauseButton = new JButton("一時停止");
            pauseButton.addActionListener(e -> {
                boolean paused = !control.paused.get();
                control.paused.set(paused);
                pauseButton.setText(paused ? "再開" : "一時停止");
            });

            String[] speeds = {"最大速度", "10日/秒", "5日/秒", "1日/秒"};
            double[] speedValues = {0.0, 10.0, 5.0, 1.0};
            JComboBox<String> speedBox = new JComboBox<>(speeds);
            speedBox.setSelectedIndex(2);
            speedBox.addActionListener(e ->
                    control.speed = speedValues[speedBox.getSelectedIndex()]);

            JPanel controls = new JPanel();
            controls.add(pauseButton);
            controls.add(new JLabel("再生速度"));
            controls.add(speedBox);
            controls.add(status);
            frame.add(controls, BorderLayout.SOUTH);

            frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
            frame.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent e) {
                    control.stopped.set(true);
                    control.paused.set(false);
                    viewer.stopDrawing();
                    frame.dispose();
                    System.exit(0);
                }
            });
            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        });

        drawThread.start();
        calcThread.start();
    }
}
