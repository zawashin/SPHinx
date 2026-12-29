package sph.micropolar.cavity;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.BasicStroke;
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
 * キャビティ流れ計算と並列に描画するリアルタイムビューワー（NumViz利用版）。
 * 流体粒子は速度の大きさ（0で青、蓋速度で赤）で色分けし、
 * 壁粒子は灰色、上壁（蓋）は太線と矢印で示す。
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
public class LiveViewer extends JPanel implements Runnable {

    private static final int WIDTH = 760;
    private static final int HEIGHT = 760;
    private static final double VIEW_MIN = -0.08;
    private static final double VIEW_MAX = 1.08;

    /** NumViz の NvPainter を継承した描画本体。 */
    static final class Painter extends NvPainter<IsphCavityFlow.Snapshot> {
        Painter() {
            super(WIDTH, HEIGHT, null, NvColorScale.defaultColorMap());
        }

        void setSnapshot(IsphCavityFlow.Snapshot snapshot) {
            this.object = snapshot;
        }

        @Override
        public void render() {
            clear(g2);
            scale = Math.min(width, height) / (VIEW_MAX - VIEW_MIN);
            xOffset = (int) Math.round(-VIEW_MIN * scale
                    + (width - scale * (VIEW_MAX - VIEW_MIN)) / 2.0);
            yOffset = (int) Math.round(VIEW_MAX * scale
                    + (height - scale * (VIEW_MAX - VIEW_MIN)) / 2.0);

            IsphCavityFlow.Snapshot snapshot = object;
            if (snapshot == null) {
                g2.setColor(colorMap.getBlack());
                g2.drawString("計算開始待ち", 12, 20);
                return;
            }

            int wallSize = Math.max(2, (int) Math.round(snapshot.dx * scale));
            g2.setColor(new Color(170, 170, 170));
            for (int i = 0; i < snapshot.wallX.length; i++) {
                int[] c = getXY(snapshot.wallX[i], snapshot.wallY[i]);
                g2.fillRect(c[0] - wallSize / 2, c[1] - wallSize / 2,
                        wallSize, wallSize);
            }

            int fluidSize = Math.max(2, (int) Math.round(snapshot.dx * scale));
            for (int i = 0; i < snapshot.x.length; i++) {
                int[] c = getXY(snapshot.x[i], snapshot.y[i]);
                double speed = Math.hypot(snapshot.vx[i], snapshot.vy[i]);
                g2.setColor(NvColorScale.color(colorMap, speed,
                        0.0, snapshot.lidSpeed));
                g2.fillOval(c[0] - fluidSize / 2, c[1] - fluidSize / 2,
                        fluidSize, fluidSize);
            }

            // キャビティ輪郭と蓋（上壁）の移動方向
            int[] topLeft = getXY(0.0, 1.0);
            int[] bottomRight = getXY(1.0, 0.0);
            int x0 = topLeft[0];
            int x1 = bottomRight[0];
            int yTop = topLeft[1];
            int yBottom = bottomRight[1];
            g2.setColor(Color.DARK_GRAY);
            g2.setStroke(new BasicStroke(1.5f));
            g2.drawRect(x0, yTop, x1 - x0, yBottom - yTop);
            g2.setStroke(new BasicStroke(4.0f));
            g2.drawLine(x0, yTop, x1, yTop);
            int arrowY = yTop - 14;
            g2.setStroke(new BasicStroke(2.0f));
            g2.drawLine(x0 + 30, arrowY, x1 - 30, arrowY);
            g2.drawLine(x1 - 30, arrowY, x1 - 44, arrowY - 6);
            g2.drawLine(x1 - 30, arrowY, x1 - 44, arrowY + 6);

            g2.setColor(colorMap.getBlack());
            g2.drawString(String.format(Locale.ROOT, "t = %.2f s",
                    snapshot.time), 12, 20);
            g2.drawString("speed: 0", 12, height - 28);
            g2.drawString(String.format(Locale.ROOT, "%.2f m/s",
                    snapshot.lidSpeed), 12, height - 12);
            NvColorScale.drawColorBar(g2, colorMap, 90, height - 24, 200, 12);
        }
    }

    private final AtomicReference<IsphCavityFlow.Snapshot> latest = new AtomicReference<>();
    private volatile boolean drawing = true;
    private volatile IsphCavityFlow.Snapshot drawn;
    private final Painter painter = new Painter();
    private final NvPanel<IsphCavityFlow.Snapshot> panel = new NvPanel<>(painter);
    private JLabel statusLabel;

    public LiveViewer() {
        setLayout(new BorderLayout());
        add(panel, BorderLayout.CENTER);
    }

    /** 計算スレッドから呼ばれる。参照を差し替えるだけなので計算を止めない。 */
    public void publish(IsphCavityFlow.Snapshot snapshot) {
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
            IsphCavityFlow.Snapshot snapshot = latest.get();
            if (snapshot != null && snapshot != drawn) {
                drawn = snapshot;
                painter.setSnapshot(snapshot);
                painter.render();
                painter.swap();
                SwingUtilities.invokeLater(() -> {
                    panel.repaint();
                    if (statusLabel != null) {
                        statusLabel.setText(String.format(Locale.ROOT, "t = %.2f s", snapshot.time));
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
    public static void renderSnapshotPng(IsphCavityFlow.Snapshot snapshot, String path) {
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
    public static void start(IsphCavityFlow solver) {
        LiveViewer viewer = new LiveViewer();
        IsphCavityFlow.Control control = solver.getControl();
        solver.setSnapshotListener(viewer::publish);

        Thread drawThread = new Thread(viewer, "drawing");
        Thread calcThread = new Thread(solver, "calculation");

        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("ISPH キャビティ流れ リアルタイム表示 (NumViz)");
            frame.setLayout(new BorderLayout());
            frame.add(viewer, BorderLayout.CENTER);

            JLabel status = new JLabel("t = 0.00 s");
            viewer.setStatusLabel(status);

            JButton pauseButton = new JButton("一時停止");
            pauseButton.addActionListener(e -> {
                boolean paused = !control.paused.get();
                control.paused.set(paused);
                pauseButton.setText(paused ? "再開" : "一時停止");
            });

            // 既定条件では計算自体が実時間の約0.2倍速なので、
            // 速度指定は小さい粒子数やゆっくり見たい場合用。
            String[] speeds = {"最大速度", "x0.5", "x0.25", "x0.1"};
            double[] speedValues = {0.0, 0.5, 0.25, 0.1};
            JComboBox<String> speedBox = new JComboBox<>(speeds);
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
