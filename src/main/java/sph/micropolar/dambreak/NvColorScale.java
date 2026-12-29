package sph.micropolar.dambreak;

import java.awt.Color;
import java.awt.Graphics2D;
import numviz.BlackGrayWhiteColorMap256;
import numviz.BlueGreenRedColorMap256;
import numviz.ColorMap;
import numviz.DarkBlueOffWhiteDarkRedColorMap256;
import numviz.HeatmapColorMap256;
import numviz.Rgb8bit;

/**
 * 値から NumViz の {@link ColorMap} の添字への変換。
 *
 * <p>NumViz の ColorMap には値から色を引く API、値域、範囲外・NaN の
 * 扱いが無いため、その変換は描画側（本クラス）の責任として明示する。
 * 仕様は次のとおりである。</p>
 *
 * <ul>
 *   <li>正規化: {@code t = (value - min) / (max - min)}。
 *       {@code max <= min} の場合は {@code t = 0} とする。</li>
 *   <li>範囲外: {@code t} を [0, 1] に切り取る（下限未満は添字0、
 *       上限超過は添字 {@code numColors - 1}）。+Infinity は上限、
 *       -Infinity は下限として扱う。</li>
 *   <li>添字: {@code round(t * (numColors - 1))}。有効範囲は
 *       0..numColors-1 で、末尾の白・黒枠（添字 numColors 以上）は
 *       使わない。</li>
 *   <li>NaN: 色表に無いマゼンタで描き、異常値であることを見分けられる
 *       ようにする。</li>
 * </ul>
 *
 * <p>カラーバー自体も NumViz には部品が無いため本クラスで描くが、
 * 色は ColorMap の表をそのまま使う。</p>
 */
final class NvColorScale {

    private NvColorScale() {
    }

    /**
     * 既定の色表。本人の指定により {@link BlueGreenRedColorMap256}
     * （青→シアン→緑→黄→赤）を既定とし、システムプロパティ
     * {@code -Dnumviz.colormap=...} で次の色表を選択できる。
     * 未知の値は既定に倒す。
     *
     * <ul>
     *   <li>{@code bluegreenred256}（既定）: 青→シアン→緑→黄→赤</li>
     *   <li>{@code blackgraywhite256}: 黒→灰→白</li>
     *   <li>{@code darkblueoffwhitedarkred256}:
     *       濃い青→オフホワイト→濃い赤（符号付き量の発散型）</li>
     *   <li>{@code heatmap256}: viridis系（暗い紫→黄、明度が単調）</li>
     *   <li>{@code rgb8bit}: 従来の {@link Rgb8bit}（虹色系）</li>
     * </ul>
     */
    static ColorMap defaultColorMap() {
        String name = System.getProperty("numviz.colormap",
                "bluegreenred256");
        if ("blackgraywhite256".equalsIgnoreCase(name)) {
            return new BlackGrayWhiteColorMap256();
        }
        if ("darkblueoffwhitedarkred256".equalsIgnoreCase(name)) {
            return new DarkBlueOffWhiteDarkRedColorMap256();
        }
        if ("heatmap256".equalsIgnoreCase(name)) {
            return new HeatmapColorMap256();
        }
        if ("rgb8bit".equalsIgnoreCase(name)) {
            return new Rgb8bit();
        }
        return new BlueGreenRedColorMap256();
    }

    /** 値に対応する色。NaN はマゼンタ。 */
    static Color color(ColorMap map, double value, double min, double max) {
        if (Double.isNaN(value)) {
            return Color.MAGENTA;
        }
        return map.getColor(index(map, value, min, max));
    }

    /** 値に対応する添字 0..numColors-1。NaN は -1。 */
    static int index(ColorMap map, double value, double min, double max) {
        if (Double.isNaN(value)) {
            return -1;
        }
        double t = (max > min) ? (value - min) / (max - min) : 0.0;
        if (t < 0.0) {
            t = 0.0;
        } else if (t > 1.0) {
            t = 1.0;
        }
        return (int) Math.round(t * (map.getNumColors() - 1));
    }

    /** 横向きカラーバーを描く。左端が min、右端が max に対応する。 */
    static void drawColorBar(Graphics2D g2, ColorMap map,
                             int x, int y, int width, int height) {
        for (int i = 0; i < width; i++) {
            double t = (width > 1) ? (double) i / (width - 1) : 0.0;
            int idx = (int) Math.round(t * (map.getNumColors() - 1));
            g2.setColor(map.getColor(idx));
            g2.fillRect(x + i, y, 1, height);
        }
        g2.setColor(Color.BLACK);
        g2.drawRect(x, y, width, height);
    }
}
