package numviz;

import java.awt.Color;

/**
 * 制御点列で定義するカラーマップの基底クラス。
 * 黒→灰→白系と濃い青→オフホワイト→濃い赤系は低・中・高の3制御点、
 * 青→緑→赤系は途中を明るくするため5制御点を使う。
 * 具体クラスは次の3系統 × 8/16/256段階である（末尾の数字は段階数で、
 * {@code Rgb8bit} のようなビット数ではない）。
 *
 * <ul>
 *   <li>青→シアン→緑→黄→赤: {@link BlueGreenRedColorMap8}、
 *       {@link BlueGreenRedColorMap16}、{@link BlueGreenRedColorMap256}</li>
 *   <li>黒→灰→白: {@link BlackGrayWhiteColorMap8}、
 *       {@link BlackGrayWhiteColorMap16}、{@link BlackGrayWhiteColorMap256}</li>
 *   <li>濃い青→オフホワイト→濃い赤:
 *       {@link DarkBlueOffWhiteDarkRedColorMap8}、
 *       {@link DarkBlueOffWhiteDarkRedColorMap16}、
 *       {@link DarkBlueOffWhiteDarkRedColorMap256}</li>
 * </ul>
 *
 * <p>生成方法は {@link HeatmapColorMap} と同じ OKLab 色空間での補間である。
 * ただし制御点の配置は弧長等間隔ではなく、正規化値 t に対する
 * 指定位置に置く区分線形補間とする。3制御点の場合は t=0、0.5、1、
 * 青→緑→赤系の5制御点の場合は青（t=0）、シアン（t=0.25）、
 * 緑（t=0.5）、黄（t=0.75）、赤（t=1）である。旧版の青→緑→赤
 * 3制御点では、t=0.25 付近と t=0.75 付近が暗めの色になっていたため、
 * 明るいシアンと黄を制御点に加えた。添字 i の色は
 * t = i / (numColors - 1) の位置の色であり、両端は低・高制御点
 * そのものになる。段階数が偶数のため t=0.5 の色は表に含まれず、
 * 中心の2色が中制御点を挟む。</p>
 *
 * <p>黒→灰→白系の256段階だけは例外である。純灰色（R=G=B）の色は
 * 0..255 の256通りしかなく、両端を黒と白に固定して256色すべてを
 * 異なる純灰色にする方法は、値が 0,1,2,...,255 と並ぶ等間隔ランプ
 * しかない。OKLab 補間をそのまま量子化すると低値側で重複が生じる
 * （実測で23色が重複）ため、この場合だけ等間隔整数ランプに切り替える。
 * 中心の2色は #7F7F7F と #808080 で、中制御点 #808080 を挟む
 * （後者は中制御点そのもの）。8・16段階は OKLab 補間のままで重複は
 * 生じない。</p>
 *
 * <p>表の作りは既存クラスの慣行に合わせる。{@code colors} は
 * {@code numColors + 2} 長で、有効添字は {@code 0..numColors-1}、
 * 末尾2枠（添字 {@code numColors}、{@code numColors + 1}）が白・黒である。
 * {@link #getWhite()} は白、{@link #getBlack()} は黒を返す。
 * 範囲外添字の扱いは基底クラスどおりで、{@code getColor(-1)} や
 * {@code getColor(numColors + 2)} は
 * {@link ArrayIndexOutOfBoundsException} になる。</p>
 *
 * <p>{@code blue} / {@code green} / {@code red} 添字は
 * {@link HeatmapColorMap} と同じく、表の中で各成分が他2成分に対して
 * 最も優位な色の添字である（同点の場合は小さい添字を採る）。
 * 黒→灰→白系では全色で成分が等しく優位成分が無いため、3添字とも
 * 0 になり、{@link #getBlue()} / {@link #getGreen()} / {@link #getRed()}
 * はいずれも先頭の黒を返す。純色が必要な場合は {@code Color.BLUE} 等を
 * 直接使うこと。</p>
 *
 * <p>値から色を引く API は基底クラスに無いため本クラスにも付けていない。
 * 値→添字変換は描画側で行う（工程2の {@code NvColorScale} が実装例）。</p>
 */
public abstract class ThreePointColorMap extends ColorMap {

    /**
     * 3制御点版。制御点は t=0、0.5、1 に置く。
     *
     * @param numColors 段階数。2以上であること
     * @param low 低制御点（t=0）の sRGB 成分
     * @param mid 中制御点（t=0.5）の sRGB 成分
     * @param high 高制御点（t=1）の sRGB 成分
     */
    protected ThreePointColorMap(int numColors, int[] low, int[] mid,
                                 int[] high) {
        this(numColors, new int[][] {low, mid, high},
                new double[] {0.0, 0.5, 1.0});
    }

    /**
     * 多制御点版。青→緑→赤系のように、途中に明るい制御点を
     * 追加する場合に使う。
     *
     * @param numColors 段階数。2以上であること
     * @param points 制御点の sRGB 成分列。2点以上であること
     * @param positions 各制御点の正規化位置。points と同じ長さで、
     *        先頭が0、末尾が1、狭義単調増加であること
     */
    protected ThreePointColorMap(int numColors, int[][] points,
                                 double[] positions) {
        if (numColors < 2) {
            throw new IllegalArgumentException(
                    "numColors must be >= 2: " + numColors);
        }
        if (points == null || positions == null
                || points.length != positions.length
                || points.length < 2) {
            throw new IllegalArgumentException(
                    "points and positions must have the same length >= 2");
        }
        if (positions[0] != 0.0
                || positions[positions.length - 1] != 1.0) {
            throw new IllegalArgumentException(
                    "positions must start at 0 and end at 1");
        }
        for (int i = 0; i < points.length; i++) {
            if (points[i] == null || points[i].length != 3) {
                throw new IllegalArgumentException(
                        "each point must have 3 components: index " + i);
            }
            for (int c : points[i]) {
                if (c < 0 || c > 255) {
                    throw new IllegalArgumentException(
                            "component out of range [0,255]: " + c);
                }
            }
            if (i > 0 && !(positions[i] > positions[i - 1])) {
                throw new IllegalArgumentException(
                        "positions must be strictly increasing");
            }
        }
        this.numColors = numColors;
        colors = new Color[numColors + 2];
        white = numColors;
        black = numColors + 1;

        int[][] rgb = sample(numColors, points, positions);
        for (int i = 0; i < numColors; i++) {
            colors[i] = new Color(rgb[i][0], rgb[i][1], rgb[i][2]);
        }
        colors[white] = new Color(255, 255, 255);
        colors[black] = new Color(0, 0, 0);

        blue = mostDominant(rgb, 2);
        green = mostDominant(rgb, 1);
        red = mostDominant(rgb, 0);
    }

    /**
     * 制御点列を OKLab 色空間で区分線形補間して n 色をサンプルする。
     * 制御点がすべて純灰色で、量子化により重複が生じる場合だけ、
     * 純灰色を保つ等間隔整数ランプに切り替える（クラスの説明を参照）。
     */
    private static int[][] sample(int n, int[][] points,
                                  double[] positions) {
        int m = points.length;
        double[][] lab = new double[m][];
        for (int i = 0; i < m; i++) {
            lab[i] = srgbToOklab(points[i]);
        }
        int[][] rgb = new int[n][];
        for (int i = 0; i < n; i++) {
            double t = (double) i / (n - 1);
            int seg = 0;
            while (seg < m - 2 && t > positions[seg + 1]) {
                seg++;
            }
            double f = (t - positions[seg])
                    / (positions[seg + 1] - positions[seg]);
            double[] p = new double[3];
            for (int k = 0; k < 3; k++) {
                p[k] = lab[seg][k] + f * (lab[seg + 1][k] - lab[seg][k]);
            }
            rgb[i] = oklabToSrgb(p);
        }
        // 端点は制御点そのものにする（変換の丸めに依存させない）
        rgb[0] = points[0].clone();
        rgb[n - 1] = points[m - 1].clone();

        boolean allGray = true;
        for (int[] point : points) {
            allGray &= isGray(point);
        }
        if (allGray && hasDuplicate(rgb)) {
            // 純灰色のまま重複を避ける唯一の方法として等間隔ランプにする。
            // n=256 では 0,1,2,...,255 になる。
            int low = points[0][0];
            int high = points[m - 1][0];
            for (int i = 0; i < n; i++) {
                int v = low + (int) Math.round(
                        (double) i * (high - low) / (n - 1));
                rgb[i] = new int[] {v, v, v};
            }
        }
        return rgb;
    }

    private static boolean isGray(int[] c) {
        return c[0] == c[1] && c[1] == c[2];
    }

    private static boolean hasDuplicate(int[][] rgb) {
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int[] c : rgb) {
            int key = (c[0] << 16) | (c[1] << 8) | c[2];
            if (!seen.add(key)) {
                return true;
            }
        }
        return false;
    }

    /** 成分 channel が他2成分に対して最も優位な色の添字（同点は小さい添字）。 */
    private static int mostDominant(int[][] rgb, int channel) {
        int best = 0;
        int bestDominance = Integer.MIN_VALUE;
        for (int i = 0; i < rgb.length; i++) {
            int other = Math.max(rgb[i][(channel + 1) % 3],
                                 rgb[i][(channel + 2) % 3]);
            int dominance = rgb[i][channel] - other;
            if (dominance > bestDominance) {
                bestDominance = dominance;
                best = i;
            }
        }
        return best;
    }

    // --- sRGB <-> OKLab 変換（Björn Ottosson の定義。
    //     HeatmapColorMap と同じ式である） ---

    private static double srgbToLinear(double c) {
        return (c <= 0.04045) ? c / 12.92
                : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static int linearToSrgb255(double c) {
        double clamped = Math.max(0.0, Math.min(1.0, c));
        double v = (clamped <= 0.0031308) ? 12.92 * clamped
                : 1.055 * Math.pow(clamped, 1.0 / 2.4) - 0.055;
        return (int) Math.round(v * 255.0);
    }

    private static double[] srgbToOklab(int[] c) {
        double r = srgbToLinear(c[0] / 255.0);
        double g = srgbToLinear(c[1] / 255.0);
        double b = srgbToLinear(c[2] / 255.0);
        double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g
                + 0.0514459929 * b);
        double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g
                + 0.1073969566 * b);
        double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g
                + 0.6299787005 * b);
        return new double[] {
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        };
    }

    private static int[] oklabToSrgb(double[] lab) {
        double l = lab[0] + 0.3963377774 * lab[1] + 0.2158037573 * lab[2];
        double m = lab[0] - 0.1055613458 * lab[1] - 0.0638541728 * lab[2];
        double s = lab[0] - 0.0894841775 * lab[1] - 1.2914855480 * lab[2];
        l = l * l * l;
        m = m * m * m;
        s = s * s * s;
        double r = +4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s;
        double g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s;
        double b = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s;
        return new int[] {
            linearToSrgb255(r), linearToSrgb255(g), linearToSrgb255(b),
        };
    }
}
